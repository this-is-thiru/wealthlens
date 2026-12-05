package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.dto.Acquisition;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * Writes the itemised capital-gains rows for a <b>V2</b> sell — one per matched buy lot.
 *
 * <p>Until this existed, only the V1 sell populated {@code trade_outcomes}, so a V2 user had
 * aggregate totals and no itemised record to file from. V1 keeps its own path
 * ({@code PortfolioService.toTradeOutcomeContext}) untouched.
 *
 * @param asset the lot being consumed, and {@code quantity} the part of it this sell takes
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class TradeOutcomeRecorder {

    /**
     * Allocates a sale's entered charge as {@link #allocate} does a code, so its parts sum exactly. It is carried beside the
     * breakdown, never in it: where the engine has no figure ({@link ChargeComputation#hasFigure}) the charge's kind is unknown,
     * so the row's total holds it and an empty breakdown makes the capital-gains summary refuse rather than overstate the gain
     * (W-230, D-439).
     */
    private static final String ENTERED_CHARGE = "ENTERED";

    /**
     * Allocates a sale's misc charges as {@link #allocate} does a code, so its parts sum to the amount entered across lots
     * (W-472). Misc charges stay user-entered — the engine does not produce them — so there is no computed figure to prefer.
     */
    private static final String MISC_CHARGE = "MISC";

    private final TradeOutcomeService tradeOutcomeService;
    private final UserChargeService userChargeService;

    private final TransactionRepository transactionRepository;

    /** One consumed lot: the asset it came from and how much of it this sell took. */
    public record MatchedLot(AssetEntity asset, double quantity, double originalQuantity) {
    }

    /**
     * Saves one row per lot and returns them, in lot order: the sale's charges and net profit are computed here once,
     * and the P&L folds these rows rather than computing them again (W-169).
     */
    public List<TradeOutcomeContext> record(UserMail userMail, AssetRequest sell, String sellTransactionId,
                                            List<MatchedLot> lots, Optional<ChargeComputation> sellComputation) {
        double totalSellQuantity = lots.stream().mapToDouble(MatchedLot::quantity).sum();
        if (totalSellQuantity <= 0) {
            log.warn("A V2 sell of {} matched no quantity; no trade outcome recorded", sell.getStockCode());
            return List.of();
        }

        List<Map<String, Double>> sellAllocation = allocate(
                sellComputation.map(ChargeComputation::amountByCode).orElseGet(Map::of),
                lots, totalSellQuantity);

        List<Map<String, Double>> enteredAllocation = allocate(
                sellComputation.filter(ChargeComputation::hasFigure).isPresent()
                        ? Map.of() : Map.of(ENTERED_CHARGE, sell.getBrokerCharges()),
                lots, totalSellQuantity);

        List<Map<String, Double>> miscAllocation = allocate(
                Map.of(MISC_CHARGE, sell.getMiscCharges()),
                lots, totalSellQuantity);

        List<TradeOutcomeContext> rows = new ArrayList<>();
        for (int i = 0; i < lots.size(); i++) {
            TradeOutcomeContext row = buildRow(userMail, sell, sellTransactionId, lots.get(i), sellAllocation.get(i),
                    enteredAllocation.get(i).getOrDefault(ENTERED_CHARGE, 0.0),
                    miscAllocation.get(i).getOrDefault(MISC_CHARGE, 0.0));
            tradeOutcomeService.saveTradeOutcome(userMail, row);
            rows.add(row);
        }
        return rows;
    }

    /**
     * Splits each charge code across the lots so the parts sum to the whole (B-6).
     *
     * <p>Pro-rating and rounding independently loses money: ₹100 across three lots is ₹33.33 each,
     * which is ₹99.99 against ₹100.00 actually charged. A paisa per split sell, and the sum of a
     * sell's {@code trade_outcomes} charges then disagrees with its {@code user_charges} total.
     *
     * <p>So each lot gets <em>the running total up to it, minus what has already been handed
     * out</em>. The last lot's running total is the whole amount by definition, so the allocation
     * sums exactly — <b>by construction rather than by a correction pass</b>. That is why this is
     * preferred over largest-remainder, which reaches the same place but needs a sort and a
     * tie-break rule, both of which are things to get wrong.
     *
     * <p>Allocation is per <em>code</em>, not on the lumped total, so every code sums to its own
     * figure and a row's total can be derived from its own lines. Which lot receives a leftover
     * paisa depends on position — and position here is FIFO lot order, which is already the
     * ordering the domain assigns meaning to.
     */
    private static List<Map<String, Double>> allocate(Map<String, Double> breakup,
                                                      List<MatchedLot> lots, double totalQuantity) {
        List<Map<String, Double>> perLot = new ArrayList<>();
        for (int i = 0; i < lots.size(); i++) {
            perLot.add(new LinkedHashMap<>());
        }
        // The breakup comes from ChargeComputation.amountByCode, whose toMap refuses a null amount (W-282).
        breakup.forEach((code, total) -> {
            double cumulativeQuantity = 0;
            double allocated = 0;
            for (int i = 0; i < lots.size(); i++) {
                cumulativeQuantity += lots.get(i).quantity();
                double upToHere = TMoney.scale(total * cumulativeQuantity / totalQuantity);
                perLot.get(i).put(code, TMoney.scale(upToHere - allocated));
                allocated = upToHere;
            }
        });
        return perLot;
    }

    private TradeOutcomeContext buildRow(UserMail userMail, AssetRequest sell, String sellTransactionId,
                                         MatchedLot lot, Map<String, Double> sellBreakup,
                                         double enteredCharge, double sellMiscCharges) {
        AssetEntity asset = lot.asset();
        Map<String, Double> buyBreakup = shareOfWhatIsLeft(buyBreakupFor(userMail, asset),
                tradeOutcomeService.buyChargesTakenFrom(userMail, asset.getId()), lot);
        TradeFigures figures = rowFigures(sell, lot, sellBreakup, enteredCharge, sellMiscCharges);

        TradeOutcomeContext.TradeOutcomeContextBuilder row = TradeOutcomeContext.builder()
                .email(userMail.getEmail())
                .stockCode(sell.getStockCode())
                .stockName(sell.getStockName())
                .exchangeName(sell.getExchangeName())
                .brokerName(sell.getBrokerName())
                .assetType(sell.getAssetType())
                .accountType(sell.getAccountType())
                .accountHolder(sell.getAccountHolder())
                .accountHolderId(sell.getAccountHolderId())
                .segment(sell.getSegment());
        buySide(row, lot, buyBreakup, figures);
        sellSide(row, sell, lot.quantity(), sellBreakup, figures);
        return row
                .totalBuyValue(figures.totalBuyValue())
                .totalSellValue(figures.totalSellValue())
                .netProfit(figures.netProfit())
                .profitPercentage(figures.profitPercentage())
                .holdingPeriodDays(ChronoUnit.DAYS.between(asset.getTransactionDate(), sell.getTransactionDate()))
                .financialYear(FinancialYear.containing(sell.getTransactionDate()).label())
                .sourceSellTransactionId(sellTransactionId)
                .build();
    }

    /**
     * The row's charges and values, each scaled to the paisa. The lumped sell total is derived from this row's own
     * allocated lines rather than computed separately, so "the total equals the sum of the columns beside it" holds
     * per row as well as across rows. Two figures that must agree come from one.
     */
    private static TradeFigures rowFigures(AssetRequest sell, MatchedLot lot, Map<String, Double> sellBreakup,
                                           double enteredCharge, double sellMiscCharges) {
        AssetEntity asset = lot.asset();
        double sellCharges = TMoney.add(TMoney.sum(sellBreakup.values()), enteredCharge);
        double buyCharges = LotChargeAllocator.deductBroker(asset, lot.quantity(), lot.originalQuantity());
        double buyMiscCharges = LotChargeAllocator.deductMisc(asset, lot.quantity(), lot.originalQuantity());

        double totalBuyValue = TMoney.scale((asset.getPrice() * lot.quantity()) + buyCharges + buyMiscCharges);
        double totalSellValue = TMoney.scale((sell.getPrice() * lot.quantity()) - sellCharges - sellMiscCharges);
        double netProfit = TMoney.scale(totalSellValue - totalBuyValue);
        return new TradeFigures(buyCharges, buyMiscCharges, sellCharges, sellMiscCharges, totalBuyValue,
                totalSellValue, netProfit, totalBuyValue > 0 ? (netProfit / totalBuyValue) * 100 : 0.0);
    }

    /** The lot's side of the row: what was bought, when, at what price and charge, and how it was acquired. */
    private void buySide(TradeOutcomeContext.TradeOutcomeContextBuilder row, MatchedLot lot,
                         Map<String, Double> buyBreakup, TradeFigures figures) {
        AssetEntity asset = lot.asset();
        row.originalBuyPrice(originalBuyPriceOf(asset))
                .corporateActionAdjustedBuyPrice(asset.getPrice())
                .buyQuantity(lot.quantity())
                .buyDate(asset.getTransactionDate())
                .buyBrokerCharges(figures.buyBrokerCharges())
                .buyMiscCharges(figures.buyMiscCharges())
                .buyChargeBreakup(buyBreakup)
                .sourceBuyLotId(asset.getId())
                .corporateActionDerived(asset.getCorporateActionType() != null)
                .appliedCorporateActions(asset.getCorporateActions())
                .acquisitionMode(Acquisition.of(asset.getCorporateActionType()).mode())
                .acquisitionCorporateAction(asset.getCorporateActionType())
                .buyExchangeName(asset.getExchangeName())
                .buySegment(asset.getSegment())
                .maturityDate(asset.getMaturityDate());
    }

    /** The sell's side of the row: the price, date, quantity and this lot's share of the sell's charges. */
    private void sellSide(TradeOutcomeContext.TradeOutcomeContextBuilder row, AssetRequest sell, double quantity,
                          Map<String, Double> sellBreakup, TradeFigures figures) {
        row.sellPrice(sell.getPrice())
                .sellQuantity(quantity)
                .sellDate(sell.getTransactionDate())
                .sellBrokerCharges(figures.sellBrokerCharges())
                .sellMiscCharges(figures.sellMiscCharges())
                .sellChargeBreakup(sellBreakup)
                .sellExchangeName(sell.getExchangeName())
                .sellSegment(sell.getSegment());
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

    /**
     * This sale's share of each buy charge: what is left of the code after the lot's earlier sales, pro-rated by the quantity
     * taken against the quantity the lot held. A share of the whole code, sale after sale, handed the tax side more than was
     * paid — a 3-share lot's STT of ₹3.00 sold singly recorded ₹1.00, ₹1.50 and ₹3.00 (W-386a).
     */
    private static Map<String, Double> shareOfWhatIsLeft(Map<String, Double> breakup, Map<String, Double> taken, MatchedLot lot) {
        if (breakup == null || breakup.isEmpty()) {
            return Map.of();
        }
        Map<String, Double> scaled = new LinkedHashMap<>();
        breakup.forEach((code, amount) -> {
            double left = TMoney.scale((amount == null ? 0.0 : amount) - taken.getOrDefault(code, 0.0));
            scaled.put(code, lot.originalQuantity() > 0 ? TMoney.scale(left * lot.quantity() / lot.originalQuantity()) : 0.0);
        });
        return scaled;
    }
}
