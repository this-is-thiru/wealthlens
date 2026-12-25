package com.thiru.wealthlens.portfolio.calculator.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.thiru.wealthlens.portfolio.calculator.dto.InterestRateResponse;
import com.thiru.wealthlens.portfolio.calculator.dto.StepUpSIPRequest;
import com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The step-up SIP rate against figures worked by hand (plans/W-380a.md (tag docs-history-m6) §5): a contribution c_m paid at the start of month m is worth
 * c_m (1 + r)^(n - m + 1) after n months; the annual rate is (1 + r)^12 - 1 (W-371a).
 */
@Tag("unit")
class StepUpSIPCalculatorTest {

    private final StepUpSIPCalculator calculator = new StepUpSIPCalculator();

    @Test
    void calculateRate_whenOnePaymentGrowsByOnePercent_answersOnePercentAMonth() {
        // Given — 1,000 × 1.01 = 1,010; 1.01^12 = 1.126825
        StepUpSIPRequest request = new StepUpSIPRequest(1_000, 0, StepUpFrequency.MONTHLY, 1, 1_010);

        // When
        InterestRateResponse rate = calculator.calculateRate(request);

        // Then
        assertThat(rate.getMonthlyRate()).isCloseTo(1.00, within(0.0));
        assertThat(rate.getAnnualRate()).isCloseTo(12.68, within(0.0));
    }

    @Test
    void calculateRate_whenStepsUpMonthly_answersTenPercentAMonth() {
        // Given — 1,000 × 1.1^2 + 1,100 × 1.1 = 1,210 + 1,210 = 2,420; 1.1^12 = 3.138428
        StepUpSIPRequest request = new StepUpSIPRequest(1_000, 0.1, StepUpFrequency.MONTHLY, 2, 2_420);

        // When
        InterestRateResponse rate = calculator.calculateRate(request);

        // Then
        assertThat(rate.getMonthlyRate()).isCloseTo(10.00, within(0.0));
        assertThat(rate.getAnnualRate()).isCloseTo(213.84, within(0.0));
    }

    @Test
    void calculateRate_whenStepsUpQuarterly_stepsAtTheFourthMonth() {
        // Given — 1,000 × (1.1^4 + 1.1^3 + 1.1^2) + 1,100 × 1.1 = 4,005.10 + 1,210 = 5,215.10
        StepUpSIPRequest request = new StepUpSIPRequest(1_000, 0.1, StepUpFrequency.QUARTERLY, 4, 5_215.10);

        // When
        InterestRateResponse rate = calculator.calculateRate(request);

        // Then
        assertThat(rate.getMonthlyRate()).isCloseTo(10.00, within(0.0));
        assertThat(rate.getAnnualRate()).isCloseTo(213.84, within(0.0));
    }

    @Test
    void calculateRate_whenTheSolveDoesNotSettle_isRefused() {
        // Given — 1,000 a month for 60 months to 1,000,000,000: unsettled after 100 steps (probe, plans/W-380a.md (tag docs-history-m6) §1)
        StepUpSIPRequest request = new StepUpSIPRequest(1_000, 0, StepUpFrequency.MONTHLY, 60, 1_000_000_000);

        // When / Then
        assertThatThrownBy(() -> calculator.calculateRate(request)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The rate could not be found for these amounts: the solve did not settle");
    }
}
