package com.thiru.wealthlens.portfolio.calculator.dto;

import com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class StepUpSIPRequest {
    @Positive
    private double initialAmount;
    /** A fraction per step: 0.1 is 10%. */
    @PositiveOrZero
    private double stepUpRate;
    @NotNull
    private StepUpFrequency stepUpFrequency;
    @Positive
    private int months;
    @Positive
    private double targetAmount;
}
