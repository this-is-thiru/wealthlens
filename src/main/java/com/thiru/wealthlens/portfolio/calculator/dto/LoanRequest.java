package com.thiru.wealthlens.portfolio.calculator.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One unknown loan fact and optional independent changes to compare with the resulting loan. */
public record LoanRequest(@NotNull Question calculationType,
        @Positive @Digits(integer = 11, fraction = 2) BigDecimal principalAmount,
        @PositiveOrZero @Digits(integer = 6, fraction = 12) BigDecimal rateOfInterest,
        @Min(1) @Max(600) Integer months,
        @Positive @Digits(integer = 11, fraction = 2) BigDecimal monthlyPayment,
        @Positive @Digits(integer = 11, fraction = 2) BigDecimal totalRepaid,
        @Valid Changes changes) {

    public LoanRequest {
        if (changes == null) {
            changes = new Changes(null, List.of(), List.of());
        }
    }

    /** The total is always part of the answer. */
    public enum Question {
        EMI, PRINCIPAL_AMOUNT, RATE_OF_INTEREST, TIME_PERIOD
    }

    /** Each comparison starts from the original terms. */
    public record Changes(@Valid Extra extra,
            @Size(max = 10) List<@NotNull @Min(1) @Max(600) Integer> otherMonths,
            @Size(max = 10) List<@NotNull @PositiveOrZero @Digits(integer = 6, fraction = 12) BigDecimal> otherRates) {
        public Changes {
            // Preserve null elements for field validation.
            otherMonths = otherMonths == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(otherMonths));
            otherRates = otherRates == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(otherRates));
        }
    }

    /** A one-time extra needs the month in which it is paid. */
    public record Extra(@NotNull @Positive @Digits(integer = 11, fraction = 2) BigDecimal amount,
            @NotNull Frequency frequency, @Min(1) @Max(1200) Integer month) {
    }

    /** Yearly extras fall on each twelfth payment. */
    public enum Frequency {
        MONTHLY, YEARLY, ONCE
    }
}
