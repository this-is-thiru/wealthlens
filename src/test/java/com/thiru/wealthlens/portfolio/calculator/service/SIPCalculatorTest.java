package com.thiru.wealthlens.portfolio.calculator.service;

import static com.thiru.wealthlens.portfolio.calculator.dto.SIPRequest.Question.FUTURE_VALUE;
import static com.thiru.wealthlens.portfolio.calculator.dto.SIPRequest.Question.MONTHLY_AMOUNT;
import static com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency.QUARTERLY;
import static com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency.YEARLY;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static java.math.BigDecimal.ZERO;
import static java.math.BigDecimal.valueOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.calculator.dto.SIPRequest;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Start-of-month examples from plans/W-791.md, with growth by subtraction. */
class SIPCalculatorTest {
    private final SIPCalculator calculator = new SIPCalculator();

    @ParameterizedTest
    @CsvSource({"0,600000,520179.45,1120179.45", "10,956245.48,678203.76,1634449.24"})
    void calculate_whenProjectingTenYears_compoundsEachContribution(int raise, double invested, double growth, double future) {
        // Given
        var request = new SIPRequest(FUTURE_VALUE, 120, valueOf(12), valueOf(5000), null, valueOf(raise), YEARLY);
        // When
        var result = calculator.calculate(request);
        // Then
        assertCanonical(invested, result.invested().doubleValue());
        assertCanonical(growth, result.growth().doubleValue());
        assertCanonical(future, result.futureValue().doubleValue());
        assertThat(result.years()).hasSize(10);
        assertCanonical(60000, result.years().getFirst().invested().doubleValue());
        assertCanonical(future, result.years().getLast().futureValue().doubleValue());
    }

    @ParameterizedTest
    @CsvSource({"0,4464", "10,3060"})
    void calculate_whenGoalGiven_roundsStartingContributionUp(int raise, double payment) {
        // Given
        var request = new SIPRequest(MONTHLY_AMOUNT, 120, valueOf(12), null, valueOf(1000000), valueOf(raise), YEARLY);
        // When
        var result = calculator.calculate(request);
        // Then
        assertCanonical(payment, result.initialAmount().doubleValue());
        assertThat(result.futureValue()).isGreaterThanOrEqualTo(valueOf(1000000));
    }

    @Test
    void calculate_whenQuarterlyRaiseInPartialYear_includesRaisedFourthPayment() {
        // Given — three payments of 100, one of 110.
        var request = new SIPRequest(FUTURE_VALUE, 4, ZERO, valueOf(100), null, valueOf(10), QUARTERLY);
        // When
        var result = calculator.calculate(request);
        // Then
        assertThat(result.years().getFirst().month()).isEqualTo(4);
        assertCanonical(410, result.futureValue().doubleValue());
        assertCanonical(0, result.growth().doubleValue());
    }

    @Test
    void validate_whenTermIsOverSixHundredMonths_refusesTerm() {
        // Given
        var request = new SIPRequest(FUTURE_VALUE, 601, ZERO, valueOf(100), null, null, null);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            // When
            var violations = factory.getValidator().validate(request);
            // Then
            assertThat(violations).extracting(v -> v.getPropertyPath().toString()).containsExactly("months");
        }
    }
}
