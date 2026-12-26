package com.thiru.wealthlens.portfolio.calculator.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** The base schedule with separate savings for each requested change. */
public record LoanResponse(Summary loan, List<Payment> schedule, Optional<Comparison> extra,
        List<Comparison> otherMonths, List<Comparison> otherRates) {
    public LoanResponse {
        schedule = List.copyOf(schedule);
        otherMonths = List.copyOf(otherMonths);
        otherRates = List.copyOf(otherRates);
    }

    /** Amounts actually repaid include the adjusted closing payment. */
    public record Summary(BigDecimal principalAmount, BigDecimal rateOfInterest, int months, BigDecimal monthlyPayment,
            BigDecimal totalRepaid, BigDecimal totalInterest, BigDecimal lastPayment) {
    }

    /** Principal repaid reconciles the opening and closing balances at paise precision. */
    public record Payment(int month, BigDecimal amountPaid, BigDecimal interest, BigDecimal principalRepaid,
            BigDecimal balance) {
    }

    /** Negative savings are additional cost or time. */
    public record Comparison(Summary loan, BigDecimal interestSaved, int monthsSaved) {
    }
}
