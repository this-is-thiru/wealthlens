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
 */
public record ReplayedHolding(List<AssetEntity> lots, Map<String, List<TradeOutcomeContext>> rowsBySale,
        Map<String, String> refusedSales, List<BonusCredit> bonusCredits) {

    /** The credit as allotted, before subsequent sales or actions change the resulting lot. */
    public record BonusCredit(HoldingKey key, String corporateActionId, LocalDate creditDate, int quantity,
            Optional<String> existingTransactionId, TradeSegment segment, String exchangeName) {
    }

    public ReplayedHolding(List<AssetEntity> lots, Map<String, List<TradeOutcomeContext>> rowsBySale,
            Map<String, String> refusedSales) {
        this(lots, rowsBySale, refusedSales, List.of());
    }

    public ReplayedHolding {
        lots = List.copyOf(lots);
        rowsBySale = Map.copyOf(rowsBySale);
        refusedSales = Map.copyOf(refusedSales);
        bonusCredits = List.copyOf(bonusCredits);
    }
}
