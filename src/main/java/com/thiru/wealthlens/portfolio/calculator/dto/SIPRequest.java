package com.thiru.wealthlens.portfolio.calculator.dto;

import com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;

/** A start-of-month SIP with an effective annual return and an optional percentage raise per step. */
public record SIPRequest(@NotNull Question calculationType, @NotNull @Min(1) @Max(600) Integer months,
        @NotNull @DecimalMin(value = "-100", inclusive = false) @Digits(integer = 6, fraction = 12) BigDecimal annualReturnPercent,
        @Positive @Digits(integer = 11, fraction = 2) BigDecimal initialAmount,
        @Positive @Digits(integer = 11, fraction = 2) BigDecimal targetAmount,
        @PositiveOrZero @Digits(integer = 6, fraction = 12) BigDecimal stepUpPercent,
        StepUpFrequency stepUpFrequency) {

    /** Selects whether the starting contribution or the goal is given. */
    public enum Question {
        FUTURE_VALUE, MONTHLY_AMOUNT
    }
}
