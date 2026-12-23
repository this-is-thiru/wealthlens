package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prices again the delivery trades whose charges a correction (W-618) or a late trade (W-625) changes. It runs before the
 * holding's rebuild, which reads the recorded charges, so one rebuild carries the new cost and gains. A trade with no recorded
 * charge keeps the one entered for it (ADR-32), and each trade is priced on the card its date finds now.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DeliveryTradeCorrection {

    private final TransactionRepository transactionRepository;
    private final HoldingRebuildDryRun holdingRebuildDryRun;
    private final UserChargeService userChargeService;
    private final UserChargeRepository userChargeRepository;
    private final ChargeRecordingGateway chargeRecordingGateway;
    private final ChargeYearRefold chargeYearRefold;

    /**
     * Prices the corrected trade and those it touches, and folds their years' charge summaries again.
     *
     * @param trade the trade as corrected and saved
     * @param tradedOnBefore the day it was dated before the correction
     */
    public void priceAgain(UserMail userMail, HoldingKey key, TransactionEntity trade, LocalDate tradedOnBefore) {
        replayable(key).ifPresent(replay -> {
            Correction correction = new Correction(key, trade, tradedOnBefore, replay);
            priceAgain(userMail, key, replay, correction::affects, Set.of(tradedOnBefore));
        });
    }

    /**
     * Prices a scheme's sales again when a trade recorded late gives them other lots, whose exit load differs. Every other charge
     * rests on the trade alone, so a holder with no scheme charge is not replayed for it.
     */
    public void priceSalesTakingOtherLots(UserMail userMail, HoldingKey key) {
        if (!userChargeRepository.existsByEmailAndAccountHolderIdAndInstrumentIdIsNotNull(key.email(), key.accountHolderId())) {
            return;
        }
        replayable(key).ifPresent(replay -> priceAgain(userMail, key, replay,
                (sale, charge) -> isSchemeSaleTakingOtherLots(replay, sale, charge), Set.of()));
    }

    /** The family's replay; empty when the rebuild that follows will refuse, with its reason. */
    private Optional<FamilyReplay> replayable(HoldingKey key) {
        return holdingRebuildDryRun.familyOf(key.email(), key).filter(family -> HoldingRebuild.refusalOf(family).isEmpty());
    }

    private void priceAgain(UserMail userMail, HoldingKey key, FamilyReplay replay,
                            BiPredicate<TransactionEntity, UserChargeEntity> isAffected, Set<LocalDate> datesLeft) {
        List<TransactionEntity> trades = transactionRepository.findRecordedInTradeOrder(key.email(),
                replay.family().stream().map(HoldingKey::stockCode).collect(Collectors.toSet()));
        Map<String, UserChargeEntity> recorded = userChargeService.findForTransactions(key.email(),
                trades.stream().map(TransactionEntity::getId).toList());
        List<TransactionEntity> affected = trades.stream()
                .filter(candidate -> recorded.containsKey(candidate.getId()))
                .filter(candidate -> isAffected.test(candidate, recorded.get(candidate.getId())))
                .toList();
        if (affected.isEmpty() && datesLeft.isEmpty()) {
            return;
        }
        // All dropped before any is priced: a charge levied once a day is levied on the first sale that finds none recorded
        userChargeRepository.deleteAll(affected.stream().map(row -> recorded.get(row.getId())).toList());
        userChargeRepository.flush();
        affected.stream().filter(row -> row.getVoidedAt() == null)
                .forEach(row -> chargeRecordingGateway.record(userMail, contextOf(row, replay)));

        chargeYearRefold.refold(key.email(), key.accountHolderId(),
                Stream.concat(datesLeft.stream(), affected.stream().map(TransactionEntity::getTransactionDate))
                        .map(FinancialYear::containing).collect(Collectors.toSet()));
    }

    private static ProfitLossContext contextOf(TransactionEntity trade, FamilyReplay replay) {
        List<BuyContext> lots = replay.replayed().rowsBySale().getOrDefault(trade.getId(), List.of()).stream()
                .map(row -> new BuyContext(row.getBuyQuantity(), row.getBuyDate(), row.getCorporateActionAdjustedBuyPrice(),
                        Optional.ofNullable(row.getAssetType())))
                .toList();
        return new ProfitLossContext(trade.getId(), trade.getQuantity(), trade.getTransactionDate(), trade.getPrice(),
                trade.getStockCode(), trade.getBrokerName(), trade.getExchangeName(), trade.getAssetType(),
                trade.getTransactionType(), trade.getCorporateActionType(), trade.getAccountHolderId(), lots, trade.getSegment());
    }

    private static boolean isLiveSale(TransactionEntity trade) {
        return trade.getTransactionType() == TransactionType.SELL && trade.getVoidedAt() == null
                && trade.getTradeNature() != TradeNature.INTRADAY;
    }

    private static boolean isSchemeSaleTakingOtherLots(FamilyReplay replay, TransactionEntity trade, UserChargeEntity charge) {
        return isLiveSale(trade) && charge.getInstrumentId() != null && takesOtherLots(replay, trade);
    }

    /** A scheme's exit load rests on how long the units sold were held. */
    private static boolean takesOtherLots(FamilyReplay replay, TransactionEntity sale) {
        Set<LotTaken> before = replay.storedRows().stream().filter(row -> sale.getId().equals(row.getSourceSellTransactionId()))
                .map(row -> new LotTaken(row.getSourceBuyLotId(), row.getBuyQuantity(), row.getBuyDate()))
                .collect(Collectors.toSet());
        Set<LotTaken> after = replay.replayed().rowsBySale().getOrDefault(sale.getId(), List.<TradeOutcomeContext>of()).stream()
                .map(row -> new LotTaken(row.getSourceBuyLotId(), row.getBuyQuantity(), row.getBuyDate()))
                .collect(Collectors.toSet());
        return !before.equals(after);
    }

    /** One correction, and which of the family's trades it changes the charges of. */
    private record Correction(HoldingKey key, TransactionEntity trade, LocalDate tradedOnBefore, FamilyReplay replay) {

        boolean affects(TransactionEntity candidate, UserChargeEntity charge) {
            if (candidate.getId().equals(trade.getId())) {
                return true;
            }
            return isLiveSale(candidate) && sharesADayTheSaleLeftOrJoined(candidate)
                    || isSchemeSaleTakingOtherLots(replay, candidate, charge);
        }

        /** The depository charge is levied once a share a day, so a sale leaving or joining a day can move it to another sale. */
        private boolean sharesADayTheSaleLeftOrJoined(TransactionEntity candidate) {
            boolean dayChanged = trade.getVoidedAt() != null || !trade.getTransactionDate().equals(tradedOnBefore);
            return trade.getTransactionType() == TransactionType.SELL && dayChanged && key.equals(HoldingKey.of(candidate))
                    && (candidate.getTransactionDate().equals(tradedOnBefore)
                            || candidate.getTransactionDate().equals(trade.getTransactionDate()));
        }
    }

    private record LotTaken(String lotId, Double quantity, LocalDate boughtOn) {
    }
}
