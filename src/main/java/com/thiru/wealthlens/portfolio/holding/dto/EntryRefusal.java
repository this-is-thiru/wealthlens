package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Why an entry could not be recorded, corrected or removed, as facts (W-718, W-732).
 *
 * @param shortSales the sales left without shares, when that is the reason, else empty
 * @param events the company events already applied after the entry's day, which the holding could not be worked out again to take
 *     (W-897); else empty
 */
public record EntryRefusal(EntryRefusalReason reason, List<ShortSale> shortSales, List<AppliedEvent> events) implements RefusalFacts {

    /** A company event already applied to the holding. */
    public record AppliedEvent(CorporateActionType type, Optional<LocalDate> recordDate) {
    }

    /** The refusal of a change whose holding could not be rebuilt. */
    public static ExplainedRefusalException of(HoldingRebuildResult refused, String message) {
        return of(refused, List.of(), message);
    }

    /** The refusal of an entry dated before {@code applied}, whose holding could not be rebuilt to take them. */
    public static ExplainedRefusalException of(HoldingRebuildResult refused, List<CorporateActionEntity> applied, String message) {
        List<AppliedEvent> events = applied.stream()
                .map(action -> new AppliedEvent(action.getType(), Optional.ofNullable(action.getRecordDate()))).toList();
        return new ExplainedRefusalException(message, new EntryRefusal(reasonOf(refused), refused.shortSales(), events));
    }

    public static ExplainedRefusalException of(EntryRefusalReason reason, String message) {
        return new ExplainedRefusalException(message, new EntryRefusal(reason, List.of(), List.of()));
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
