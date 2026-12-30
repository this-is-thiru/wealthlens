package com.thiru.wealthlens.portfolio.calculator.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.math.BigDecimal;
import java.util.Optional;

/**
 * Why a loan cannot be worked out, beside the sentence (W-850).
 *
 * @param field the field of the request that is missing; empty for every other reason
 * @param mustExceed the amount the payment, or all payments together, must be more than; empty where none is
 */
public record LoanRefusal(Reason reason, Optional<String> field, Optional<BigDecimal> mustExceed) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        FIELD_MISSING,
        /** Neither the monthly payment nor the total was given, or both were. */
        PAYMENT_OR_TOTAL_NEEDED,
        /** The payment never ends the loan. */
        PAYMENT_WITHIN_INTEREST,
        PAYMENTS_BELOW_PRINCIPAL,
        TOTAL_WITHOUT_INTEREST,
        /** At no interest, the total can only be the amount borrowed. */
        TOTAL_NOT_THE_PRINCIPAL,
        RATE_TOO_HIGH,
        LOAN_TOO_LONG,
        EXTRA_PAYMENT_OUTSIDE_LOAN
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new LoanRefusal(reason, Optional.empty(), Optional.empty()));
    }

    public static ExplainedRefusalException missing(String field) {
        return new ExplainedRefusalException("Field '" + field + "' is required",
                new LoanRefusal(Reason.FIELD_MISSING, Optional.of(field), Optional.empty()));
    }

    public static ExplainedRefusalException notAbove(Reason reason, BigDecimal mustExceed, String message) {
        return new ExplainedRefusalException(message, new LoanRefusal(reason, Optional.empty(), Optional.of(mustExceed)));
    }
}
