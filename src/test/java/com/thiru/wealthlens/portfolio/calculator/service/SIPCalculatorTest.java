package com.thiru.wealthlens.portfolio.calculator.service;

import static com.thiru.wealthlens.portfolio.calculator.dto.SIPRequest.Question.ANNUAL_RETURN;
import static com.thiru.wealthlens.portfolio.calculator.dto.SIPRequest.Question.FUTURE_VALUE;
import static com.thiru.wealthlens.portfolio.calculator.dto.SIPRequest.Question.MONTHLY_AMOUNT;
import static com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency.QUARTERLY;
import static com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency.YEARLY;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static java.math.BigDecimal.ZERO;
import static java.math.BigDecimal.valueOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.calculator.dto.SIPRefusal;
import com.thiru.wealthlens.portfolio.calculator.dto.SIPRefusal.Reason;
import com.thiru.wealthlens.portfolio.calculator.dto.SIPRequest;
import com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import jakarta.validation.Validation;
import java.math.BigDecimal;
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

    /** The projections above asked the other way round, a year's nil growth, and a loss: 0.99 to the twelfth is 0.886384871716. */
    @ParameterizedTest
    @CsvSource({"120,5000,0,YEARLY,1120179.45,12.0000", "120,5000,10,YEARLY,1634449.24,12.0000", "4,100,10,QUARTERLY,410,0.0000",
        "1,1000,0,YEARLY,990,-11.3615", "1,1000,0,YEARLY,2000,409500.0000"})
    void calculate_whenReturnAsked_answersTheReturnThatReachesTheGoal(int months, int initial, int raise, StepUpFrequency frequency,
            BigDecimal target, double percent) {
        // Given
        var request = new SIPRequest(ANNUAL_RETURN, months, null, valueOf(initial), target, valueOf(raise), frequency);
        // When
        var result = calculator.calculate(request);
        // Then
        assertCanonical(percent, result.annualReturnPercent().doubleValue());
        assertCanonical(target.doubleValue(), result.futureValue().doubleValue());
        assertCanonical(initial, result.initialAmount().doubleValue());
    }

    @Test
    void calculate_whenNoReturnUpToDoublingEachMonthReachesTheGoal_refuses() {
        // Given
        var request = new SIPRequest(ANNUAL_RETURN, 1, null, valueOf(1000), valueOf(2001), null, null);
        // When / Then
        assertThatThrownBy(() -> calculator.calculate(request)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reaching targetAmount would need a return above 100% a month");
    }

    @Test
    void calculate_whenAKnownFigureIsMissing_refusesNamingIt() {
        // When / Then
        assertThatThrownBy(() -> calculator.calculate(new SIPRequest(FUTURE_VALUE, 12, null, valueOf(1000), null, null, null)))
                .hasMessage("Field 'annualReturnPercent' is required");
        assertThatThrownBy(() -> calculator.calculate(new SIPRequest(ANNUAL_RETURN, 12, null, valueOf(1000), null, null, null)))
                .hasMessage("Field 'targetAmount' is required");
        assertThatThrownBy(() -> calculator.calculate(new SIPRequest(ANNUAL_RETURN, 12, null, null, valueOf(1000), null, null)))
                .hasMessage("Field 'initialAmount' is required");
    }

    /** At the most, 100% a month, 1,000 a month for two months grows to (1,000 x 2 + 1,000) x 2 = 6,000. */
    @Test
    void calculate_whenRefused_saysWhyAndWhichField() {
        // Given
        var withinReach = new SIPRequest(ANNUAL_RETURN, 2, null, valueOf(1000), valueOf(6000), null, null);
        var outOfReach = new SIPRequest(ANNUAL_RETURN, 2, null, valueOf(1000), valueOf(6001), null, null);
        var noFrequency = new SIPRequest(FUTURE_VALUE, 12, ZERO, valueOf(1000), null, valueOf(10), null);
        var noGoal = new SIPRequest(ANNUAL_RETURN, 12, null, valueOf(1000), null, null, null);

        // When / Then
        assertCanonical(6000, calculator.calculate(withinReach).futureValue().doubleValue());
        assertThat(RefusalFacts.of(() -> calculator.calculate(outOfReach))).isEqualTo(new SIPRefusal(Reason.RETURN_TOO_HIGH, "targetAmount"));
        assertThat(RefusalFacts.of(() -> calculator.calculate(noFrequency))).isEqualTo(new SIPRefusal(Reason.FIELD_MISSING, "stepUpFrequency"));
        assertThat(RefusalFacts.of(() -> calculator.calculate(noGoal))).isEqualTo(new SIPRefusal(Reason.FIELD_MISSING, "targetAmount"));
    }
}
