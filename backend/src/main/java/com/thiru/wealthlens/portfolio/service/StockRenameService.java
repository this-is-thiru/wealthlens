package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.service.ChargeStockRenameService;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.HeldTradeEntity;
import com.thiru.wealthlens.portfolio.entity.InstrumentFundSharesEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.HeldTradeRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentBondFactsRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentFundSharesRepository;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import java.util.List;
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
    private final HeldTradeRepository heldTradeRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final InstrumentAliasRepository instrumentAliasRepository;
    private final InstrumentFundSharesRepository instrumentFundSharesRepository;
    private final InstrumentBondFactsRepository instrumentBondFactsRepository;
    private final ChargeStockRenameService chargeStockRenameService;

    public void rename(CorporateActionEntity rename) {
        String stockCode = rename.getStockCode();
        String toStockCode = rename.getToStockCode();
        String toStockName = rename.getToStockName();
        if (!stockCode.equals(toStockCode)) {
            refuseFactClash(stockCode, toStockCode);
            chargeStockRenameService.refuseClash(stockCode, toStockCode);
        }

        List<AssetEntity> lots = portfolioRepository.findByStockCode(stockCode);
        lots.forEach(lot -> {
            lot.setStockCode(toStockCode);
            lot.setStockName(toStockName);
            lot.getCorporateActions().add(rename);
        });
        portfolioRepository.saveAll(lots);

        List<TransactionEntity> transactions = transactionRepository.findByStockCode(stockCode);
        transactions.forEach(transaction -> {
            transaction.setStockCode(toStockCode);
            transaction.setStockName(toStockName);
            transaction.getCorporateActions().add(rename);
            renameRequest(transaction.getAssetRequest(), toStockCode, toStockName);
        });
        transactionRepository.saveAll(transactions);

        List<HeldTradeEntity> held = heldTradeRepository.findByStockCode(stockCode);
        held.forEach(row -> {
            row.setStockCode(toStockCode);
            row.setStockName(toStockName);
            renameRequest(row.getAssetRequest(), toStockCode, toStockName);
        });
        heldTradeRepository.saveAll(held);

        int outcomes = tradeOutcomeRepository.renameStock(stockCode, toStockCode, toStockName);
        int aliases = instrumentAliasRepository.renameStock(stockCode, toStockCode);
        int fundShares = instrumentFundSharesRepository.renameStock(stockCode, toStockCode);
        int bondFacts = instrumentBondFactsRepository.renameStock(stockCode, toStockCode);
        chargeStockRenameService.rename(stockCode, toStockCode);
        log.info("Renamed {} to {}: {} lots, {} transactions, {} held, {} outcomes, {} aliases, {} fund shares, {} bond facts",
                stockCode, toStockCode, lots.size(), transactions.size(), held.size(), outcomes, aliases, fundShares, bondFacts);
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
    }

    private Set<String> taxYears(String stockCode) {
        return instrumentFundSharesRepository.findByStockCode(stockCode).stream().map(InstrumentFundSharesEntity::getTaxYear)
                .collect(Collectors.toSet());
    }
}
