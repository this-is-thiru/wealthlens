package com.thiru.wealthlens.brokercharges.service;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.dto.context.ChargeContext;
import com.thiru.wealthlens.brokercharges.dto.context.LotSlice;
import com.thiru.wealthlens.brokercharges.dto.enums.AmountBasis;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.brokercharges.dto.enums.ProfileGapReason;
import com.thiru.wealthlens.brokercharges.dto.response.ProfileGapReport;
import com.thiru.wealthlens.brokercharges.engine.ChargeEngine;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.service.ledger.HoldingLedger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes the mark off stored charges that were gaps for want of a scheme profile and are not any more: a purchase, which no profile
 * charges, and a sale whose scheme has a profile now (W-666, W-667). A row changes only when every amount stays what it was, here and in
 * what a holding cost, so nothing already recorded is re-priced (ADR-32). Meant to run once on each database; a second run finds only
 * the rows it left.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class ProfileGapReview {

    private static final int CASH_SEGMENT_LOT_SIZE = 1;

    private final ChargeEngine chargeEngine;
    private final UserChargeRepository userChargeRepository;
    private final HoldingLedger holdingLedger;
    private final TradeOutcomeRepository tradeOutcomeRepository;

    public ProfileGapReport review() {
        List<ProfileGapReport.Left> left = new ArrayList<>();
        int settled = 0;
        for (UserChargeEntity charge : userChargeRepository
                .findByResolutionOrderByTransactionDateAscIdAsc(ChargeResolution.NO_INSTRUMENT_PROFILE)) {
            Optional<ProfileGapReason> reason = settle(charge);
            if (reason.isEmpty()) {
                settled++;
            }
            reason.map(why -> ProfileGapReport.Left.of(charge, why)).ifPresent(left::add);
        }
        log.info("Reviewed the charges without a scheme profile: {} settled, {} left", settled, left.size());
        return new ProfileGapReport(settled, List.copyOf(left));
    }

    /** Why the charge was left, or empty when it was settled. */
    private Optional<ProfileGapReason> settle(UserChargeEntity charge) {
        Optional<TransactionEntity> recorded = tradeOf(charge);
        List<LotSlice> lots = charge.getEvent() == ChargeEvent.SELL ? lotsOf(charge) : List.of();
        if (recorded.isEmpty() || (charge.getEvent() == ChargeEvent.SELL && lots.isEmpty())) {
            return Optional.of(ProfileGapReason.TRADE_NOT_RECORDED);
        }
        TransactionEntity trade = recorded.get();
        ChargeComputation computation = chargeEngine.compute(contextOf(charge, trade, lots));
        if (computation.resolution().isUnresolved()) {
            return Optional.of(ProfileGapReason.STILL_A_GAP);
        }
        // A nil the engine did not stand behind left the entered charge in the holding's cost; standing behind it now would drop that
        boolean enteredChargeCounts = !charge.hasFigure() && trade.getBrokerCharges() != 0;
        if (enteredChargeCounts || !charged(charge.getAmountByCode()).equals(charged(computation.amountByCode()))) {
            return Optional.of(ProfileGapReason.AMOUNT_WOULD_CHANGE);
        }
        // The lines stay as recorded: a sale's own record holds a copy, which a new line of nothing would no longer match
        charge.setResolution(computation.resolution());
        charge.setInstrumentId(computation.instrumentId());
        userChargeRepository.save(charge);
        return Optional.empty();
    }

    private Optional<TransactionEntity> tradeOf(UserChargeEntity charge) {
        return holdingLedger.entryOf(charge.getEmail(), charge.getTransactionId())
                .filter(HoldingEntry.Trade.class::isInstance)
                .map(entry -> ((HoldingEntry.Trade) entry).row());
    }

    /** The lots the sale took, or none when they are not all recorded with their day of purchase. */
    private List<LotSlice> lotsOf(UserChargeEntity charge) {
        List<TradeOutcomeEntity> sold = tradeOutcomeRepository
                .findByEmailAndSourceSellTransactionIdOrderById(charge.getEmail(), charge.getTransactionId());
        if (sold.stream().anyMatch(lot -> lot.getBuyDate() == null || lot.getSellQuantity() == null)) {
            return List.of();
        }
        // Units a scheme lets go free are counted as used up: what earlier sales took of the lot is not on this record, and a load
        // worked out too high leaves the row alone, where one too low would settle it wrongly
        return sold.stream()
                .map(lot -> new LotSlice(lot.getSellQuantity(), lot.getBuyDate(), lot.getOriginalBuyPrice(),
                        lot.getSellQuantity(), lot.getSellQuantity()))
                .toList();
    }

    private static ChargeContext contextOf(UserChargeEntity charge, TransactionEntity trade, List<LotSlice> lots) {
        return new ChargeContext(
                charge.getEmail(), charge.getTransactionId(), charge.getOrderId(), charge.getStockCode(), charge.getAccountHolderId(),
                charge.getBrokerName(), charge.getAssetType(), charge.getSegment(), charge.getExchange(), null, charge.getEvent(),
                charge.getTransactionDate(), trade.getCorporateActionType(), charge.getQuantity(), trade.getPrice(),
                CASH_SEGMENT_LOT_SIZE, Map.of(AmountBasis.TURNOVER, charge.getTurnover()), lots, Map.of());
    }

    /** A line of nothing is no charge: priced with its profile, a sale has a nil exit load that the stored charge lacks. */
    private static Map<String, Double> charged(Map<String, Double> amountByCode) {
        return amountByCode.entrySet().stream().filter(line -> line.getValue() != 0)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
