package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolderResetResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReset;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.HoldingCorrectionRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.importing.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.HeldTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import jakarta.persistence.EntityManager;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resets all portfolio and trade-charge data for one broker and account holder in a single transaction (W-586g g3,
 * D-1473, D-1474): deletes the pair's scoped rows, refolds affected P&L years (gains and charges) from what remains,
 * and publishes {@link HoldingsReset} so tax drafts for those years turn stale.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class BrokerHolderResetService {

    static final List<ChargeEvent> TRADE_CHARGE_EVENTS = List.of(ChargeEvent.BUY, ChargeEvent.SELL);

    private final AccountHolders accountHolders;
    private final CustodyTransferRepository custodyTransferRepository;
    private final PortfolioRepository portfolioRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final TransactionRepository transactionRepository;
    private final TradeAmendmentRepository tradeAmendmentRepository;
    private final HoldingCorrectionRepository holdingCorrectionRepository;
    private final SecurityMovementRepository securityMovementRepository;
    private final HeldTradeRepository heldTradeRepository;
    private final PendingTradeRepository pendingTradeRepository;
    private final CoveredPeriodRepository coveredPeriodRepository;
    private final BrokerImportStartRepository brokerImportStartRepository;
    private final UserChargeRepository userChargeRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;
    private final ProfitAndLossService profitAndLossService;
    private final ApplicationEventPublisher events;
    private final EntityManager entityManager;

    public BrokerHolderResetResponse reset(String email, String holderId, BrokerName broker, String confirmHolderName) {
        AccountHolderEntity holder = accountHolders.resolve(email, Optional.of(holderId));
        if (!holder.getName().equals(confirmHolderName)) {
            throw new BadRequestException("Confirmation name does not match the account holder's name");
        }
        refuseIfCustodyTransferTouchesBroker(email, holder.getId(), broker);

        String resolvedHolderId = holder.getId();
        List<TradeOutcomeEntity> outcomesToDelete = tradeOutcomeRepository
                .findByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        List<TransactionEntity> tradesToDelete = transactionRepository
                .findByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        List<UserChargeEntity> chargesToDelete = userChargeRepository
                .findByEmailAndAccountHolderIdAndBrokerNameAndEventIn(email, resolvedHolderId, broker, TRADE_CHARGE_EVENTS);
        Set<String> affectedStocks = collectAffectedStocks(email, resolvedHolderId, broker, tradesToDelete);
        List<String> touchedYears = collectTouchedYears(outcomesToDelete, chargesToDelete);

        List<String> tradeIds = tradesToDelete.stream().map(TransactionEntity::getId).toList();
        long deletedAmendments = tradeIds.isEmpty() ? 0
                : tradeAmendmentRepository.deleteByEmailAndTransactionIdIn(email, tradeIds);
        long deletedLots = portfolioRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedOutcomes = tradeOutcomeRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedTrades = transactionRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedCorrections = holdingCorrectionRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedMovements = securityMovementRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedHeldTrades = heldTradeRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedPending = pendingTradeRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedCovered = coveredPeriodRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedStarts = brokerImportStartRepository.deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);
        long deletedCharges = userChargeRepository.deleteByEmailAndAccountHolderIdAndBrokerNameAndEventIn(
                email, resolvedHolderId, broker, TRADE_CHARGE_EVENTS);
        long deletedAppliedActions = appliedCorporateActionRepository
                .deleteByEmailAndAccountHolderIdAndBrokerName(email, resolvedHolderId, broker);

        // Flush all deletes before checking remaining lots (C6) and refolding P&L from remaining rows (C4, D-1448).
        entityManager.flush();

        long deletedWatermarks = deleteUnusedWatermarks(email, broker, affectedStocks);
        recomputeProfitAndLoss(email, resolvedHolderId, touchedYears);
        if (!touchedYears.isEmpty()) {
            events.publishEvent(new HoldingsReset(email, resolvedHolderId, broker, touchedYears));
        }

        log.info("Reset broker {} for holder {}: lots={}, outcomes={}, trades={}, charges={}, years={}",
                broker, resolvedHolderId, deletedLots, deletedOutcomes, deletedTrades, deletedCharges, touchedYears);
        return new BrokerHolderResetResponse(
                resolvedHolderId, broker, deletedLots, deletedOutcomes, deletedTrades, deletedAmendments,
                deletedCorrections, deletedMovements, deletedHeldTrades, deletedPending, deletedCovered, deletedStarts,
                deletedCharges, deletedAppliedActions, deletedWatermarks, touchedYears);
    }

    private void refuseIfCustodyTransferTouchesBroker(String email, String holderId, BrokerName broker) {
        List<CustodyTransferEntity> transfers = custodyTransferRepository.findLiveTouchingBroker(email, holderId, broker);
        if (!transfers.isEmpty()) {
            CustodyTransferEntity first = transfers.getFirst();
            throw new BadRequestException("Cannot reset " + broker + " for this account holder while custody transfer "
                    + first.getId() + " (" + first.getTransferDate() + ", " + first.getFromBroker() + " -> "
                    + first.getToBroker() + ") references it");
        }
    }

    private Set<String> collectAffectedStocks(String email, String holderId, BrokerName broker,
                                              List<TransactionEntity> tradesToDelete) {
        Set<String> stocks = new LinkedHashSet<>();
        for (AssetEntity lot : portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(email, broker, holderId)) {
            if (lot.getStockCode() != null) {
                stocks.add(lot.getStockCode());
            }
        }
        for (AppliedCorporateActionEntity applied : appliedCorporateActionRepository
                .findByEmailAndAccountHolderIdAndBrokerName(email, holderId, broker)) {
            if (applied.getStockCode() != null) {
                stocks.add(applied.getStockCode());
            }
        }
        for (TransactionEntity trade : tradesToDelete) {
            if (trade.getStockCode() != null) {
                stocks.add(trade.getStockCode());
            }
        }
        return stocks;
    }

    private static List<String> collectTouchedYears(List<TradeOutcomeEntity> outcomes, List<UserChargeEntity> charges) {
        Set<String> years = new TreeSet<>();
        for (TradeOutcomeEntity outcome : outcomes) {
            if (outcome.getSellDate() != null && outcome.getAssetType() != AssetType.LAND_OR_BUILDING) {
                years.add(FinancialYear.containing(outcome.getSellDate()).label());
            }
        }
        for (UserChargeEntity charge : charges) {
            if (charge.getTransactionDate() != null) {
                years.add(FinancialYear.containing(charge.getTransactionDate()).label());
            }
        }
        return List.copyOf(years);
    }

    private long deleteUnusedWatermarks(String email, BrokerName broker, Set<String> affectedStocks) {
        long deleted = 0;
        for (String stockCode : affectedStocks) {
            if (!portfolioRepository.existsByEmailAndBrokerNameAndStockCode(email, broker, stockCode)) {
                deleted += lastlyPerformedCorporateActionRepo.deleteByEmailAndBrokerNameAndStockCode(email, broker, stockCode);
            }
        }
        return deleted;
    }

    private void recomputeProfitAndLoss(String email, String holderId, List<String> touchedYears) {
        for (String financialYear : touchedYears) {
            FinancialYear fy = FinancialYear.parse(financialYear);
            List<TradeOutcomeEntity> remainingSales = tradeOutcomeRepository
                    .findByEmailAndSellDateBetween(email, fy.startsOn().minusDays(1), fy.endsOn().plusDays(1))
                    .stream()
                    .filter(row -> row.getAssetType() != AssetType.LAND_OR_BUILDING)
                    .filter(row -> holderId.equals(row.getAccountHolderId()))
                    .toList();
            List<UserChargeEntity> remainingCharges = userChargeRepository
                    .findByEmailAndAccountHolderIdAndEventInAndTransactionDateBetween(
                            email, holderId, TRADE_CHARGE_EVENTS, fy.startsOn(), fy.endsOn());
            profitAndLossService.recomputeGains(email, holderId, financialYear, remainingSales);
            profitAndLossService.recomputeCharges(email, holderId, financialYear, remainingCharges);
        }
    }
}
