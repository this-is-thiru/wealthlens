package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.service.ChargeStockRenameService;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.StockCodeFold;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.InstrumentFundSharesEntity;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentBondFactsRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentFundSharesRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentMaturityRepository;
import com.thiru.wealthlens.portfolio.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.intake.ImportFileReads;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves an instrument to its new code and name everywhere the app looks it up (W-356, D-1174): lots, transactions and the
 * request a held trade is redriven through, held rows, sale outcomes, the instrument registry, the fund and bond facts and the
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
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final InstrumentAliasRepository instrumentAliasRepository;
    private final InstrumentService instrumentService;
    private final InstrumentFundSharesRepository instrumentFundSharesRepository;
    private final InstrumentBondFactsRepository instrumentBondFactsRepository;
    private final InstrumentMaturityRepository instrumentMaturityRepository;
    private final ChargeStockRenameService chargeStockRenameService;
    private final ImportFileReads importFileReads;
    private final SecurityMovementRepository securityMovementRepository;
    private final CustodyTransferRepository custodyTransferRepository;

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

        int outcomes = tradeOutcomeRepository.renameStock(stockCode, toStockCode, toStockName);
        int aliases = instrumentAliasRepository.renameStock(stockCode, toStockCode);
        if (!stockCode.equals(toStockCode)) {
            instrumentService.close(stockCode);
        }
        int fundShares = instrumentFundSharesRepository.renameStock(stockCode, toStockCode);
        int bondFacts = instrumentBondFactsRepository.renameStock(stockCode, toStockCode);
        int maturities = instrumentMaturityRepository.renameStock(stockCode, toStockCode);
        int movements = securityMovementRepository.renameStock(stockCode, toStockCode, toStockName);
        int transfers = custodyTransferRepository.renameStock(stockCode, toStockCode, toStockName);
        ChargeStockRenameService.Renamed charges = chargeStockRenameService.rename(stockCode, toStockCode);
        log.info("Moved {} to {}: {} lots, {} transactions, {} held, {} outcomes, {} aliases, {} fund shares, {} bond facts,"
                        + " {} maturities, {} movements, {} custody transfers", stockCode, toStockCode, lots.size(), transactions.size(), held.size(),
                outcomes, aliases, fundShares, bondFacts, maturities, movements, transfers);
        return new StockCodeFold(lots.size(), transactions.size(), held.size(), outcomes, aliases, fundShares, bondFacts,
                maturities, charges.profiles(), charges.charges(), 0, 0, movements, transfers);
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
                throw new IllegalArgumentException("The recorded renames of " + stockCode + " form a loop (" + String.join(" → ", codes)
                        + " → " + rename.getToStockCode() + "); correct them before entering a trade");
            }
            next = renameOf(rename.getToStockCode());
        }
        if (!renames.isEmpty()) {
            String steps = renames.stream().map(rename -> rename.getToStockCode() + " (ex-date " + rename.getExDate() + ")")
                    .collect(Collectors.joining(", then "));
            throw new IllegalArgumentException(stockCode + " was renamed " + steps + "; enter the trade under "
                    + renames.getLast().getToStockCode());
        }
    }

    /** The latest recorded change of this code to another; a name-only change keeps the code and retires nothing. */
    private Optional<CorporateActionEntity> renameOf(String stockCode) {
        List<CorporateActionEntity> renames = importFileReads.actions(stockCode,
                List.of(CorporateActionType.NAME_OR_SYMBOL_CHANGE));
        if (renames.stream().anyMatch(rename -> rename.getToStockCode() == null || rename.getToStockCode().isBlank())) {
            throw new IllegalArgumentException("A recorded rename of " + stockCode + " names no new code; correct it before entering a"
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
            throw new IllegalArgumentException(stockCode + " cannot become " + toStockCode + ": both have fund shares for " + years
                    + ", and one would be lost; remove one before renaming");
        }
        if (instrumentBondFactsRepository.findByStockCode(stockCode).isPresent()
                && instrumentBondFactsRepository.findByStockCode(toStockCode).isPresent()) {
            throw new IllegalArgumentException(stockCode + " cannot become " + toStockCode + ": both have bond facts, and one would be"
                    + " lost; remove one before renaming");
        }
        if (instrumentMaturityRepository.findByStockCode(stockCode).isPresent()
                && instrumentMaturityRepository.findByStockCode(toStockCode).isPresent()) {
            throw new IllegalArgumentException(stockCode + " cannot become " + toStockCode + ": both have a maturity, and one would be"
                    + " lost; remove one before renaming");
        }
    }

    private Set<String> taxYears(String stockCode) {
        return instrumentFundSharesRepository.findByStockCode(stockCode).stream().map(InstrumentFundSharesEntity::getTaxYear)
                .collect(Collectors.toSet());
    }
}
