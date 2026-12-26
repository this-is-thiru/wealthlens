package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.util.List;

/**
 * Why an entry could not be recorded, corrected or removed, as facts (W-718, W-732).
 *
 * @param shortSales the sales left without shares, when that is the reason, else empty
 */
public record EntryRefusal(EntryRefusalReason reason, List<ShortSale> shortSales) {

    /** The refusal of a change whose holding could not be rebuilt. */
    public static ExplainedRefusalException of(HoldingRebuildResult refused, String message) {
        return new ExplainedRefusalException(message, new EntryRefusal(reasonOf(refused), refused.shortSales()));
    }

    public static ExplainedRefusalException of(EntryRefusalReason reason, String message) {
        return new ExplainedRefusalException(message, new EntryRefusal(reason, List.of()));
    }

    private static EntryRefusalReason reasonOf(HoldingRebuildResult refused) {
        return switch (refused.status()) {
            case REFUSED_V1_FLOW -> EntryRefusalReason.RECORDED_IN_FIRST_FLOW;
            case REFUSED_MOVED_LOTS -> EntryRefusalReason.SHARES_GIVEN_OR_MOVED;
            case REFUSED_NOT_REPLAYED, REBUILT, UNCHANGED -> refused.shortSales().isEmpty()
                    ? EntryRefusalReason.HISTORY_NOT_REPLAYED : EntryRefusalReason.SALE_SHORT_OF_SHARES;
        };
    }
}
