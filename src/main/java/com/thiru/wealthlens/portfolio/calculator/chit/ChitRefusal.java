package com.thiru.wealthlens.portfolio.calculator.chit;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.math.BigDecimal;
import java.util.Optional;

/**
 * Why a chit cannot be worked out, beside the sentence (W-878).
 *
 * @param field the part of the request at fault, by its path in it
 * @param instalment the instalment's number, where one is the reason
 * @param atMost the most the amount may be, where an amount is the reason
 */
public record ChitRefusal(Reason reason, String field, Optional<Integer> instalment, Optional<BigDecimal> atMost) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        LENGTH_MISSING,
        /** The instalment count and the years and months differ. */
        LENGTHS_DIFFER,
        LENGTH_OUT_OF_RANGE,
        /** The payout is dated by neither a month number nor a date, or by both. */
        PAYOUT_DAY_NEEDED,
        INSTALMENT_OUTSIDE_CHIT,
        INSTALMENT_LISTED_TWICE,
        /** Money received later is dated on or before the payout. */
        DEFERRED_NOT_AFTER_PAYOUT,
        MORE_THAN_THE_PRIZE,
        MORE_THAN_THE_INSTALMENT,
        OFFSET_BEFORE_PAYOUT,
        /** The return to compare with is -100% or below. */
        BENCHMARK_TOO_LOW
    }

    static ExplainedRefusalException of(Reason reason, String field, String message) {
        return new ExplainedRefusalException(message, new ChitRefusal(reason, field, Optional.empty(), Optional.empty()));
    }

    static ExplainedRefusalException ofInstalment(Reason reason, String field, int instalment, String message) {
        return new ExplainedRefusalException(message, new ChitRefusal(reason, field, Optional.of(instalment), Optional.empty()));
    }

    static ExplainedRefusalException moreThanThePrize(RupeeAmount prize, String message) {
        return new ExplainedRefusalException(message,
                new ChitRefusal(Reason.MORE_THAN_THE_PRIZE, "payout.amount", Optional.empty(), Optional.of(prize.amount())));
    }

    static ExplainedRefusalException moreThanTheInstalment(String field, int instalment, RupeeAmount due, String message) {
        return new ExplainedRefusalException(message,
                new ChitRefusal(Reason.MORE_THAN_THE_INSTALMENT, field, Optional.of(instalment), Optional.of(due.amount())));
    }
}
