package com.thiru.wealthlens.portfolio.charges.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * Why a trade's charges could not be worked out in the fee calculator, as facts beside the sentence (W-885).
 *
 * @param field the field of the trade at fault, or of the purchase where {@code lot} names one
 * @param lot the purchase at fault, by its place in {@code lots} counted from 0; empty where none is
 */
public record FeeCalculationRefusal(Reason reason, String field, Optional<Integer> lot) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        MISSING,
        NOT_ABOVE_NIL,
        BELOW_NIL,
        /** The brokers to compare are named apart, so the trade names none. */
        NOT_EXPECTED,
        /** A purchase is dated after the sale. */
        BOUGHT_AFTER_THE_SALE,
        /** A purchase is said to have sold more than it had. */
        MORE_SOLD_THAN_ALLOTTED,
        /** The purchases' quantities do not come to the sale's. */
        LOTS_DO_NOT_ADD_UP
    }

    public static ExplainedRefusalException of(Reason reason, String field, String message) {
        return new ExplainedRefusalException(message, new FeeCalculationRefusal(reason, field, Optional.empty()));
    }

    public static ExplainedRefusalException ofLot(Reason reason, String field, int lot, String message) {
        return new ExplainedRefusalException(message, new FeeCalculationRefusal(reason, field, Optional.of(lot)));
    }
}
