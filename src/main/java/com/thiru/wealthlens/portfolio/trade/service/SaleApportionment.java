package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.holding.dto.Acquisition;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.service.TradeOutcomeRecorder.MatchedLot;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The arithmetic of a sale, saving nothing: which lots it takes, and each taken lot's row of charges and figures. One
 * implementation for the trade path ({@link PortfolioService}, {@link TradeOutcomeRecorder}) and a holding's replay
 * ({@code HoldingReplay}, W-540d1a), so the stored figures and the replayed ones cannot come from two copies that drift.
 * It changes the lots it is handed, as a sale does: quantities fall and buy charges are taken ({@link LotChargeAllocator}).
 */
public final class SaleApportionment {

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

    private SaleApportionment() {
    }

    /**
     * What a lot's past says that the lot itself does not hold: read from the stores on the trade path, from the replay's own
     * history in a replay.
     */
    public interface LotFacts {

        /** What the buy was charged, by code; empty when the buy predates the engine. */
        Map<String, Double> buyBreakup(AssetEntity lot);

        /** The buy charges, by code, that the lot's earlier sales already took. */
        Map<String, Double> buyChargesTaken(AssetEntity lot);

        /** The price the lot was bought at, before any corporate-action adjustment. */
        double originalBuyPrice(AssetEntity lot);
    }

    /** One lot's share of a sale's charges: the engine's codes, the entered charge and the misc charge. */
    private record SaleShare(Map<String, Double> sellBreakup, double enteredCharge, double miscCharge) {
    }

    /**
     * Takes a sale's quantity from the lots FIFO, in the order given, lowering each lot's quantity and naming the sale on it.
     * Quantities compare within {@code DoubleUtil}'s tolerance (W-274). The caller checks first that the lots hold enough.
     */
    public static List<MatchedLot> match(List<AssetEntity> lots, double quantity, String sellTransactionId) {
        double sellQuantity = quantity;
        Iterator<AssetEntity> stockEntitiesIterator = lots.iterator();
        List<MatchedLot> matchedLots = new ArrayList<>();
        while (PortfolioService.isLeftToSell(sellQuantity)) {
            AssetEntity assetEntity = stockEntitiesIterator.next();
            assetEntity.getSellTransactionIds().add(sellTransactionId);
            Double assetQuantity = assetEntity.getQuantity();

            if (PortfolioService.takesWholeLot(sellQuantity, assetQuantity)) {
                matchedLots.add(new MatchedLot(assetEntity, assetQuantity, assetQuantity));
                assetEntity.setQuantity(0D);
                sellQuantity = sellQuantity - assetQuantity;
            } else {
                matchedLots.add(new MatchedLot(assetEntity, sellQuantity, assetQuantity));
                assetEntity.setQuantity(assetQuantity - sellQuantity);
                sellQuantity = 0;
            }
        }
        return matchedLots;
    }

    /**
     * One row per lot, in lot order: the sale's charges and net profit, computed here once, so the P&amp;L folds these rows
     * rather than computing them again (W-169). Empty when the sale matched no quantity.
     */
    public static List<TradeOutcomeContext> rows(String email, AssetRequest sell, String sellTransactionId, List<MatchedLot> lots,
                                                 Optional<ChargeComputation> sellComputation, LotFacts lotFacts) {
        double totalSellQuantity = lots.stream().mapToDouble(MatchedLot::quantity).sum();
        if (totalSellQuantity <= 0) {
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
            SaleShare share = new SaleShare(sellAllocation.get(i),
                    enteredAllocation.get(i).getOrDefault(ENTERED_CHARGE, 0.0),
                    miscAllocation.get(i).getOrDefault(MISC_CHARGE, 0.0));
            rows.add(row(email, sell, sellTransactionId, lots.get(i), share, lotFacts));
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

    private static TradeOutcomeContext row(String email, AssetRequest sell, String sellTransactionId, MatchedLot lot,
                                           SaleShare share, LotFacts lotFacts) {
        AssetEntity asset = lot.asset();
        Map<String, Double> buyBreakup = shareOfWhatIsLeft(lotFacts.buyBreakup(asset), lotFacts.buyChargesTaken(asset), lot);
        TradeFigures figures = rowFigures(sell, lot, share.sellBreakup(), share.enteredCharge(), share.miscCharge());

        TradeOutcomeContext.TradeOutcomeContextBuilder row = TradeOutcomeContext.builder()
                .email(email)
                .stockCode(sell.getStockCode())
                .stockName(sell.getStockName())
                .isin(sell.getIsin())
                .exchangeName(sell.getExchangeName())
                .brokerName(sell.getBrokerName())
                .assetType(sell.getAssetType())
                .accountHolderId(sell.getAccountHolderId())
                .segment(sell.getSegment());
        buySide(row, lot, buyBreakup, figures, lotFacts.originalBuyPrice(asset));
        sellSide(row, sell, lot.quantity(), share.sellBreakup(), figures);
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

        double totalSellValue = TMoney.scale((sell.getPrice() * lot.quantity()) - sellCharges - sellMiscCharges);
        if (asset.getCostEvidence() == CostEvidence.UNKNOWN_COST) {
            return new TradeFigures(buyCharges, buyMiscCharges, sellCharges, sellMiscCharges, 0.0, totalSellValue, 0.0, 0.0);
        }
        double totalBuyValue = TMoney.scale((asset.getPrice() * lot.quantity()) + buyCharges + buyMiscCharges);
        double netProfit = TMoney.scale(totalSellValue - totalBuyValue);
        return new TradeFigures(buyCharges, buyMiscCharges, sellCharges, sellMiscCharges, totalBuyValue,
                totalSellValue, netProfit, totalBuyValue > 0 ? (netProfit / totalBuyValue) * 100 : 0.0);
    }

    /** The lot's side of the row: what was bought, when, at what price and charge, and how it was acquired. */
    private static void buySide(TradeOutcomeContext.TradeOutcomeContextBuilder row, MatchedLot lot,
                                Map<String, Double> buyBreakup, TradeFigures figures, double originalBuyPrice) {
        AssetEntity asset = lot.asset();
        row.originalBuyPrice(originalBuyPrice)
                .corporateActionAdjustedBuyPrice(asset.getPrice())
                .buyQuantity(lot.quantity())
                .buyDate(asset.getTransactionDate())
                .buyBrokerCharges(figures.buyBrokerCharges())
                .buyMiscCharges(figures.buyMiscCharges())
                .buyChargeBreakup(buyBreakup)
                .sourceBuyLotId(asset.getId())
                .sourceBuyEntryId(asset.getBuyTransactionIds() != null && asset.getBuyTransactionIds().size() == 1
                        ? asset.getBuyTransactionIds().getFirst() : null)
                .corporateActionDerived(asset.getCorporateActionType() != null)
                .appliedCorporateActions(asset.getCorporateActions())
                .acquisitionMode(Acquisition.of(asset.getCorporateActionType()).mode())
                .acquisitionCorporateAction(asset.getCorporateActionType())
                .buyExchangeName(asset.getExchangeName())
                .buySegment(asset.getSegment())
                .maturityDate(asset.getMaturityDate())
                .costEvidence(asset.getCostEvidence() != null ? asset.getCostEvidence() : CostEvidence.COMPLETE)
                .acquisitionDateBound(asset.getAcquisitionDateBound() != null
                        ? asset.getAcquisitionDateBound() : AcquisitionDateBound.EXACT)
                .previousOwnerAcquisition(asset.getPreviousOwnerAcquisition());
    }

    /** The sell's side of the row: the price, date, quantity and this lot's share of the sell's charges. */
    private static void sellSide(TradeOutcomeContext.TradeOutcomeContextBuilder row, AssetRequest sell, double quantity,
                                 Map<String, Double> sellBreakup, TradeFigures figures) {
        row.disposalCorporateAction(sell.getCorporateActionType())
                .sellPrice(sell.getPrice())
                .sellQuantity(quantity)
                .sellDate(sell.getTransactionDate())
                .sellBrokerCharges(figures.sellBrokerCharges())
                .sellMiscCharges(figures.sellMiscCharges())
                .sellChargeBreakup(sellBreakup)
                .sellExchangeName(sell.getExchangeName())
                .sellSegment(sell.getSegment());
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
