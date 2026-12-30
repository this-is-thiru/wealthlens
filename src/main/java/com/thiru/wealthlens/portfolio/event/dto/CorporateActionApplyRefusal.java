package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * Why company events were not applied, as facts beside the sentence (W-883). A trade that needs the event applied first is refused with
 * the same facts.
 *
 * @param event the event at fault; empty where the request itself is
 */
public record CorporateActionApplyRefusal(Reason reason, Optional<Event> event) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        /** The request names no broker, and does not ask for all of them. */
        BROKER_MISSING,
        /** The month is not one a quarter starts in. */
        NOT_A_QUARTERS_START,
        /** A bonus has no allotment date on file, from which its shares are held. */
        ALLOTMENT_DATE_MISSING,
        /** A split's ratio on file cannot be read. */
        RATIO_NOT_READ,
        /** An event of this type is recorded and changes no holding. */
        RECORDED_ONLY,
        /** An event of this type is applied by each user at each broker, not for everyone at once. */
        APPLIED_BY_EACH_USER
    }

    /** The event, as a page names it. */
    public record Event(String id, CorporateActionType type, String stockCode) {
    }

    public static ExplainedRefusalException ofRequest(Reason reason, String message) {
        return new ExplainedRefusalException(message, new CorporateActionApplyRefusal(reason, Optional.empty()));
    }

    public static ExplainedRefusalException ofEvent(Reason reason, CorporateActionEntity action, String message) {
        return new ExplainedRefusalException(message, new CorporateActionApplyRefusal(reason,
                Optional.of(new Event(action.getId(), action.getType(), action.getStockCode()))));
    }
}
