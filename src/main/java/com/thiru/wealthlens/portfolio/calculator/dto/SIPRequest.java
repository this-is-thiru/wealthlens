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

/** A start-of-month SIP with an effective annual return and an optional percentage raise per step; the question's own unknown is not read. */
public record SIPRequest(@NotNull Question calculationType, @NotNull @Min(1) @Max(600) Integer months,
        @DecimalMin(value = "-100", inclusive = false) @Digits(integer = 6, fraction = 12) BigDecimal annualReturnPercent,
        @Positive @Digits(integer = 11, fraction = 2) BigDecimal initialAmount,
        @Positive @Digits(integer = 11, fraction = 2) BigDecimal targetAmount,
        @PositiveOrZero @Digits(integer = 6, fraction = 12) BigDecimal stepUpPercent,
        StepUpFrequency stepUpFrequency) {

    /** What is asked; the other two of the starting contribution, the return and the goal are given. */
    public enum Question {
        FUTURE_VALUE, MONTHLY_AMOUNT, ANNUAL_RETURN
    }
}
