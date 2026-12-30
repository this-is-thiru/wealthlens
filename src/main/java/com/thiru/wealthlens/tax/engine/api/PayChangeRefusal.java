package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.Optional;

/**
 * Why a pay change cannot be tried, beside the sentence (W-851).
 *
 * @param code the component, employer's fund or provident fund term in the way; empty where none is
 * @param cashAsEntered what the pay as entered leaves in cash after tax, where that is already below the least asked for
 */
public record PayChangeRefusal(Reason reason, Optional<String> code, Optional<Money> cashAsEntered) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        NOTHING_MAY_MOVE,
        /** The year's rules have no such component, or there is no such fund. */
        NOT_KNOWN,
        NOT_PAY,
        NOT_AN_OWN_CONTRIBUTION,
        /** The employer's provident fund contribution moves only with basic pay. */
        FOLLOWS_BASIC_PAY,
        /** The component that funds the moves was named as one of them. */
        FUNDS_THE_MOVES,
        /** The component that funds the moves is in no job, or in more than one. */
        NOT_IN_ONE_JOB,
        ENTERED_TWICE,
        NOT_ENTERED,
        /** Whether the provident fund is worked out on dearness allowance too is not stated. */
        PROVIDENT_FUND_BASE_NOT_STATED,
        PROVIDENT_FUND_TERM_CHANGES_NOTHING,
        CASH_FLOOR_NOT_AN_AMOUNT,
        CASH_BELOW_FLOOR,
        CHECK_BREADTH_OUT_OF_RANGE
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new PayChangeRefusal(reason, Optional.empty(), Optional.empty()));
    }

    public static ExplainedRefusalException naming(Reason reason, String code, String message) {
        return new ExplainedRefusalException(message, new PayChangeRefusal(reason, Optional.of(code), Optional.empty()));
    }

    public static ExplainedRefusalException cashBelowFloor(Money cashAsEntered, String message) {
        return new ExplainedRefusalException(message,
                new PayChangeRefusal(Reason.CASH_BELOW_FLOOR, Optional.empty(), Optional.of(cashAsEntered)));
    }
}
