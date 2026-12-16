package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A holding as its entries make it: every lot, sold out or not, each with its buy transaction's id as its own, and each sale's
 * rows in lot order.
 *
 * @param rowsBySale each replayed sale's rows, by the sale's transaction id
 * @param refusedSales each sale the replay could not take from the lots it held, with the reason, by the sale's transaction id
 * @param bonusCredits each bonus credit the replay made, with its identity
 * @param conversionCredits each lot a demerger or a conversion made, with the source lot it came from (W-540e2b, W-540i1)
 * @param refusedActions each action whose credits the replay could not match to a parent, with the reason, by the action's id
 *     (family-wide, so a per-key view keeps it whole; W-540e2b F1)
 * @param refusedMovedLots each gift debit or outward custody transfer the replay could not apply to the lots it names, with
 *     the reason, by the gift debit's or transfer's id
 */
public record ReplayedHolding(List<AssetEntity> lots, Map<String, List<TradeOutcomeContext>> rowsBySale,
        Map<String, String> refusedSales, List<BonusCredit> bonusCredits, List<ConversionCredit> conversionCredits,
        Map<String, String> refusedActions, Map<String, String> refusedMovedLots) {

    /** The credit as allotted, before subsequent sales or actions change the resulting lot. */
    public record BonusCredit(HoldingKey key, String corporateActionId, LocalDate creditDate, int quantity,
            Optional<String> existingTransactionId, TradeSegment segment, String exchangeName) {
    }

    /**
     * The credit a conversion lot was allotted, before later sales or actions change the resulting lot (W-540e2b D2, W-540i1). Its
     * identity is the action and the source lot, so a quantity change keeps the credit's id and corrects it in place. The quantity
     * is fractional for a mutual-fund conversion.
     */
    public record ConversionCredit(HoldingKey key, String corporateActionId, String sourceLotId, LocalDate creditDate,
            double quantity, Optional<String> existingTransactionId, TradeSegment segment, String exchangeName,
            String stockName, double price, double brokerCharges, double miscCharges, String isin) {
    }

    public ReplayedHolding(List<AssetEntity> lots, Map<String, List<TradeOutcomeContext>> rowsBySale,
            Map<String, String> refusedSales) {
        this(lots, rowsBySale, refusedSales, List.of(), List.of(), Map.of(), Map.of());
    }

    public ReplayedHolding(List<AssetEntity> lots, Map<String, List<TradeOutcomeContext>> rowsBySale,
            Map<String, String> refusedSales, List<BonusCredit> bonusCredits) {
        this(lots, rowsBySale, refusedSales, bonusCredits, List.of(), Map.of(), Map.of());
    }

    public ReplayedHolding(List<AssetEntity> lots, Map<String, List<TradeOutcomeContext>> rowsBySale,
            Map<String, String> refusedSales, List<BonusCredit> bonusCredits, List<ConversionCredit> conversionCredits,
            Map<String, String> refusedActions) {
        this(lots, rowsBySale, refusedSales, bonusCredits, conversionCredits, refusedActions, Map.of());
    }

    public ReplayedHolding {
        lots = List.copyOf(lots);
        rowsBySale = Map.copyOf(rowsBySale);
        refusedSales = Map.copyOf(refusedSales);
        bonusCredits = List.copyOf(bonusCredits);
        conversionCredits = List.copyOf(conversionCredits);
        refusedActions = Map.copyOf(refusedActions);
        refusedMovedLots = Map.copyOf(refusedMovedLots);
    }
}
