package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * What is wrong in a company event as it was entered, as facts beside the sentence (W-879). {@link CorporateActionRefusal} says why a
 * well-entered one is refused.
 *
 * @param field the field at fault, by its path in the request, or in the leg where {@code leg} names one
 * @param leg the place in {@code legs}, counted from 0, where one leg is at fault
 */
public record CorporateActionEntryRefusal(Reason reason, String field, Optional<Integer> leg) implements RefusalFacts {

    /** What is wrong with the field. */
    public enum Reason {
        MISSING,
        /** Sent blank, where it is left out when there is none. */
        BLANK,
        /** The code starts or ends with a space. */
        OUTER_SPACE,
        /** An event of this type has no such field. */
        NOT_FOR_THIS_TYPE,
        /** Not two whole numbers above nil, such as 1:1. */
        RATIO_NOT_READ,
        /** The ratio does not have a part for each company. */
        RATIO_PARTS_DIFFER,
        /** The shares of the cost do not make up 100%, or one is not above nil. */
        COST_NOT_WHOLE,
        NOT_ABOVE_ZERO,
        /** The window opens, closes and settles in another order. */
        DATES_OUT_OF_ORDER,
        /** The leg's date is not the event's ex-date. */
        NOT_THE_EX_DATE,
        /** An event of this type needs other legs, or another number of them. */
        LEGS_DO_NOT_FIT,
        /** The stock allotted is on file as another kind. */
        KIND_DIFFERS
    }

    public static ExplainedRefusalException of(Reason reason, String field, String message) {
        return new ExplainedRefusalException(message, new CorporateActionEntryRefusal(reason, field, Optional.empty()));
    }

    public static ExplainedRefusalException ofLeg(Reason reason, int leg, String field, String message) {
        return new ExplainedRefusalException(message, new CorporateActionEntryRefusal(reason, field, Optional.of(leg)));
    }

    public static ExplainedRefusalException ofLegs(String message) {
        return of(Reason.LEGS_DO_NOT_FIT, "legs", message);
    }
}
