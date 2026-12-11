package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * Writes the itemised capital-gains rows for a sell — one per matched buy lot — so a sale has an itemised record to
 * file from, not only the profit-and-loss totals.
 *
 * @param asset the lot being consumed, and {@code quantity} the part of it this sell takes
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class TradeOutcomeRecorder {

    private final TradeOutcomeService tradeOutcomeService;
    private final UserChargeService userChargeService;

    private final TransactionRepository transactionRepository;

    /** One consumed lot: the asset it came from and how much of it this sell took. */
    public record MatchedLot(AssetEntity asset, double quantity, double originalQuantity) {
    }

    /**
     * Saves one row per lot and returns them, in lot order: the sale's charges and net profit are computed once, by
     * {@link SaleApportionment}, and the P&amp;L folds these rows rather than computing them again (W-169).
     */
    public List<TradeOutcomeContext> record(UserMail userMail, AssetRequest sell, String sellTransactionId,
                                            List<MatchedLot> lots, Optional<ChargeComputation> sellComputation) {
        List<TradeOutcomeContext> rows = SaleApportionment.rows(userMail.getEmail(), sell, sellTransactionId, lots,
                sellComputation, lotFacts(userMail));
        if (rows.isEmpty()) {
            log.warn("A V2 sell of {} matched no quantity; no trade outcome recorded", sell.getStockCode());
            return rows;
        }
        rows.forEach(row -> tradeOutcomeService.saveTradeOutcome(userMail, row));
        return rows;
    }

    /** A lot's past as the stores hold it: the buy's charge row, the rows of its earlier sales, its buy transaction. */
    private SaleApportionment.LotFacts lotFacts(UserMail userMail) {
        return new SaleApportionment.LotFacts() {
            @Override
            public Map<String, Double> buyBreakup(AssetEntity lot) {
                return buyBreakupFor(userMail, lot);
            }

            @Override
            public Map<String, Double> buyChargesTaken(AssetEntity lot) {
                return tradeOutcomeService.buyChargesTakenFrom(userMail, lot.getId());
            }

            @Override
            public double originalBuyPrice(AssetEntity lot) {
                return originalBuyPriceOf(lot);
            }
        };
    }

    /**
     * The buy price as it was actually transacted, before any corporate-action adjustment.
     *
     * <p>{@code AssetEntity.price} is the <em>current</em> price of the lot, which a bonus or split
     * rewrites. Recording both means a row can still show what was paid; recording only the
     * adjusted figure — which is what happened until now, both fields being assigned the same
     * value — loses that permanently once the lot is consumed.
     */
    private double originalBuyPriceOf(AssetEntity asset) {
        return asset.getBuyTransactionIds().stream()
                .findFirst()
                .flatMap(transactionRepository::findById)
                .map(TransactionEntity::getPrice)
                .orElseGet(() -> {
                    log.debug("No source buy transaction for lot {}; recording the adjusted price as"
                            + " the original", asset.getId());
                    return asset.getPrice();
                });
    }

    /**
     * Splits a parent lot's remaining buy charges and per-code breakdown between the parent and a demerged child lot in
     * the demerger's cost-of-acquisition ratio (W-474; 1961 s.49(2C)-(2D); 2025 s.73(1) Sl. 14-15).
     */
    public void splitBuyChargesForDemerger(AssetEntity parent, AssetEntity child, double secondaryPricePercentage) {
        UserMail userMail = UserMail.from(parent.getEmail());
        Map<String, Double> originalBreakup = buyBreakupFor(userMail, parent);
        if (!originalBreakup.isEmpty()) {
            Map<String, Double> taken = parent.getId() == null ? Map.of()
                    : tradeOutcomeService.buyChargesTakenFrom(userMail, parent.getId());
            Map<String, Double> childBreakup = new LinkedHashMap<>();
            Map<String, Double> parentBreakup = new LinkedHashMap<>();
            originalBreakup.forEach((code, originalAmount) -> {
                double original = originalAmount == null ? 0.0 : originalAmount;
                double remaining = TMoney.scale(original - taken.getOrDefault(code, 0.0));
                double childShare = TMoney.scale(remaining * secondaryPricePercentage / 100.0);
                childBreakup.put(code, childShare);
                parentBreakup.put(code, TMoney.scale(original - childShare));
            });
            child.setBuyChargeBreakup(childBreakup);
            parent.setBuyChargeBreakup(parentBreakup);
            double childBroker = TMoney.sum(childBreakup.values());
            child.setBrokerCharges(childBroker);
            parent.setBrokerCharges(TMoney.scale(parent.getBrokerCharges() - childBroker));
        } else {
            double remainingBroker = TMoney.scale(parent.getBrokerCharges() - parent.getAllocatedBuyCharges());
            double childBroker = TMoney.scale(remainingBroker * secondaryPricePercentage / 100.0);
            child.setBrokerCharges(childBroker);
            parent.setBrokerCharges(TMoney.scale(parent.getBrokerCharges() - childBroker));
        }
        double remainingMisc = TMoney.scale(parent.getMiscCharges() - parent.getAllocatedBuyMiscCharges());
        double childMisc = TMoney.scale(remainingMisc * secondaryPricePercentage / 100.0);
        child.setMiscCharges(childMisc);
        parent.setMiscCharges(TMoney.scale(parent.getMiscCharges() - childMisc));
    }

    /**
     * What the engine recorded against the buy, by code.
     *
     * <p>A demerged lot (or its reduced parent) carries its own apportioned breakdown on the lot (W-474); every other
     * lot reads {@code user_charges} from its first buy transaction. Empty when the buy predates the engine.
     */
    private Map<String, Double> buyBreakupFor(UserMail userMail, AssetEntity asset) {
        if (asset.getBuyChargeBreakup() != null && !asset.getBuyChargeBreakup().isEmpty()) {
            return asset.getBuyChargeBreakup();
        }
        return asset.getBuyTransactionIds().stream()
                .findFirst()
                .flatMap(id -> userChargeService.findOptionalForTransaction(userMail.getEmail(), id))
                .map(UserChargeEntity::getAmountByCode)
                .orElseGet(Map::of);
    }
}
