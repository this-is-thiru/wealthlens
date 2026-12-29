package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.charges.service.ChargeStockRenameService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.StockCodeFold;
import com.thiru.wealthlens.portfolio.instrument.dto.StockMoveRefusal;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentFundSharesEntity;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentValuationEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentFundSharesRepository;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentLinks;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentValuationRepository;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves an instrument to its new code and name everywhere the app looks it up (W-356, D-1174): lots, transactions and the
 * request a held trade is redriven through, held rows, every table that links to the instrument ({@link InstrumentLinks}) and the
 * charge side — whatever their date, since after the change the old code names no other instrument. The old code stays as the
 * fact on the stored action and on the action's copy each lot and transaction carries. A fact that the new code already holds
 * for the same year or start date is refused before anything moves, since one of the two would be lost.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class StockRenameService {

    private final PortfolioRepository portfolioRepository;
    private final TransactionRepository transactionRepository;
    private final PendingTradeRepository pendingTradeRepository;
    private final InstrumentService instrumentService;
    private final InstrumentFundSharesRepository instrumentFundSharesRepository;
    private final InstrumentValuationRepository instrumentValuationRepository;
    private final InstrumentLinks instrumentLinks;
    private final ChargeStockRenameService chargeStockRenameService;
    private final ImportFileReads importFileReads;

    public void rename(CorporateActionEntity rename) {
        move(rename.getStockCode(), rename.getToStockCode(), rename.getToStockName(), Optional.of(rename));
    }

    /**
     * Moves every row of a code to another, refusing first a fact both codes hold. A recorded rename is added to each moved lot's
     * and transaction's corporate-action copies; a fold (W-532) records none, since nothing happened to the instrument.
     *
     * @return what moved where; the corporate actions and guards are the caller's to move, so they read 0 here
     */
    StockCodeFold move(String stockCode, String toStockCode, String toStockName, Optional<CorporateActionEntity> rename) {
        if (!stockCode.equals(toStockCode)) {
            refuseFactClash(stockCode, toStockCode);
            chargeStockRenameService.refuseClash(stockCode, toStockCode);
        }
        instrumentService.openFor(stockCode, toStockCode, toStockName);

        List<AssetEntity> lots = portfolioRepository.findByStockCode(stockCode);
        lots.forEach(lot -> {
            lot.setStockCode(toStockCode);
            lot.setStockName(toStockName);
            rename.ifPresent(lot.getCorporateActions()::add);
        });
        portfolioRepository.saveAll(lots);

        List<TransactionEntity> transactions = transactionRepository.findByStockCode(stockCode);
        transactions.forEach(transaction -> {
            transaction.setStockCode(toStockCode);
            transaction.setStockName(toStockName);
            rename.ifPresent(transaction.getCorporateActions()::add);
            renameRequest(transaction.getAssetRequest(), toStockCode, toStockName);
        });
        transactionRepository.saveAll(transactions);

        List<PendingTradeEntity> held = pendingTradeRepository.findByStockCode(stockCode);
        held.forEach(row -> {
            row.setStockCode(toStockCode);
            row.setStockName(toStockName);
            renameRequest(row.getAssetRequest(), toStockCode, toStockName);
        });
        pendingTradeRepository.saveAll(held);

        Map<String, Integer> linked = instrumentLinks.move(stockCode, toStockCode, toStockName);
        if (!stockCode.equals(toStockCode)) {
            instrumentService.close(stockCode);
        }
        ChargeStockRenameService.Renamed charges = chargeStockRenameService.rename(stockCode, toStockCode);
        log.info("Moved {} to {}: {} lots, {} transactions, {} held, and by link {}", stockCode, toStockCode, lots.size(),
                transactions.size(), held.size(), linked);
        return new StockCodeFold(lots.size(), transactions.size(), held.size(), linked.get("portfolio.trade_outcomes"),
                linked.get("portfolio.instrument_aliases"), linked.get("portfolio.instrument_fund_shares"), charges.profiles(),
                charges.charges(), 0, 0, linked.get("portfolio.security_movements"), linked.get("portfolio.custody_transfers"));
    }

    /**
     * Refuses a trade under a code a recorded rename has retired, whatever the trade's date, naming the code to use (W-356b,
     * D-1175): every row of the old code moves on the apply, so a trade entered later under it would be left behind alone.
     * Renames are followed to the latest code.
     */
    @Transactional(readOnly = true)
    public void requireCurrentCode(String stockCode) {
        List<CorporateActionEntity> renames = new ArrayList<>();
        Set<String> codes = new LinkedHashSet<>(List.of(stockCode));
        Optional<CorporateActionEntity> next = renameOf(stockCode);
        while (next.isPresent()) {
            CorporateActionEntity rename = next.get();
            renames.add(rename);
            if (!codes.add(rename.getToStockCode())) {
                throw TradeRefusal.of(TradeRefusalReason.RENAME_NOT_USABLE, "The recorded renames of " + stockCode + " form a loop (" + String.join(" → ", codes)
                        + " → " + rename.getToStockCode() + "); correct them before entering a trade");
            }
            next = renameOf(rename.getToStockCode());
        }
        if (!renames.isEmpty()) {
            String steps = renames.stream().map(rename -> rename.getToStockCode() + " (ex-date " + rename.getExDate() + ")")
                    .collect(Collectors.joining(", then "));
            throw TradeRefusal.of(TradeRefusalReason.STOCK_RENAMED, stockCode + " was renamed " + steps + "; enter the trade under "
                    + renames.getLast().getToStockCode());
        }
    }

    /** The latest recorded change of this code to another; a name-only change keeps the code and retires nothing. */
    private Optional<CorporateActionEntity> renameOf(String stockCode) {
        List<CorporateActionEntity> renames = importFileReads.actions(stockCode,
                List.of(CorporateActionType.NAME_OR_SYMBOL_CHANGE));
        if (renames.stream().anyMatch(rename -> rename.getToStockCode() == null || rename.getToStockCode().isBlank())) {
            throw TradeRefusal.of(TradeRefusalReason.RENAME_NOT_USABLE, "A recorded rename of " + stockCode + " names no new code; correct it before entering a"
                    + " trade");
        }
        return renames.stream().filter(rename -> !stockCode.equals(rename.getToStockCode()))
                .max(Comparator.comparing(CorporateActionEntity::getExDate));
    }

    /** A held or temporary trade is recorded later through the request it kept, so the request carries the new code too. */
    private static void renameRequest(AssetRequest request, String toStockCode, String toStockName) {
        if (request != null) {
            request.setStockCode(toStockCode);
            request.setStockName(toStockName);
        }
    }

    private void refuseFactClash(String stockCode, String toStockCode) {
        Set<String> years = taxYears(stockCode);
        years.retainAll(taxYears(toStockCode));
        if (!years.isEmpty()) {
            throw StockMoveRefusal.ofYears(stockCode, toStockCode, years,
                    stockCode + " cannot become " + toStockCode + ": both have fund shares for " + years
                    + ", and one would be lost; remove one before renaming");
        }
        Set<LocalDate> days = valuedOn(stockCode);
        days.retainAll(valuedOn(toStockCode));
        if (!days.isEmpty()) {
            throw StockMoveRefusal.ofDays(StockMoveRefusal.Reason.BOTH_HAVE_VALUE, stockCode, toStockCode, days,
                    stockCode + " cannot become " + toStockCode + ": both have a value for " + days
                    + ", and one would be lost; remove one before renaming");
        }
    }

    private Set<LocalDate> valuedOn(String stockCode) {
        return instrumentValuationRepository.findByStockCode(stockCode).stream().map(InstrumentValuationEntity::getValuedOn)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private Set<String> taxYears(String stockCode) {
        return instrumentFundSharesRepository.findByStockCode(stockCode).stream().map(InstrumentFundSharesEntity::getTaxYear)
                .collect(Collectors.toSet());
    }
}
