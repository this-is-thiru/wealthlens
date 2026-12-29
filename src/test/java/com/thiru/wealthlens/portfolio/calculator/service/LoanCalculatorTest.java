package com.thiru.wealthlens.portfolio.calculator.service;

import static com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Question.EMI;
import static com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Question.PRINCIPAL_AMOUNT;
import static com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Question.RATE_OF_INTEREST;
import static com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Question.TIME_PERIOD;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static java.math.BigDecimal.ZERO;
import static java.math.BigDecimal.valueOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.thiru.wealthlens.portfolio.calculator.dto.LoanRefusal;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRefusal.Reason;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Changes;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Extra;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Frequency;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanResponse;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanResponse.Payment;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** Independent reference amounts from plans/W-791.md. */
class LoanCalculatorTest {
    private final LoanCalculator calculator = new LoanCalculator();

    @Test
    void calculate_whenPaymentRoundsUp_adjustsLastPaymentAndCarriesBalance() {
        // Given
        var request = new LoanRequest(EMI, valueOf(100000), valueOf(12), 12, null, null, null);
        // When
        LoanResponse result = calculator.calculate(request);
        // Then
        var loan = result.loan();
        assertCanonical(100000, loan.principalAmount().doubleValue());
        assertThat(loan.rateOfInterest()).isEqualByComparingTo("12.0000");
        assertThat(loan.months()).isEqualTo(12);
        assertCanonical(8885, loan.monthlyPayment().doubleValue());
        assertCanonical(106618.46, loan.totalRepaid().doubleValue());
        assertCanonical(6618.46, loan.totalInterest().doubleValue());
        assertCanonical(8883.46, loan.lastPayment().doubleValue());
        assertThat(result.schedule()).hasSize(12);
        Payment first = result.schedule().getFirst();
        assertThat(first.month()).isOne();
        assertCanonical(8885, first.amountPaid().doubleValue());
        assertCanonical(1000, first.interest().doubleValue());
        assertCanonical(7885, first.principalRepaid().doubleValue());
        assertCanonical(92115, first.balance().doubleValue());
        assertCanonical(921.15, result.schedule().get(1).interest().doubleValue());
        assertCanonical(84151.15, result.schedule().get(1).balance().doubleValue());
        assertThat(result.extra()).isEmpty();
        assertThat(result.otherMonths()).isEmpty();
        assertThat(result.otherRates()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"100000,8885,12.0026", "120000,10000,0.0000"})
    void calculate_whenRateUnknown_solvesAnnualPercent(long principal, long payment, BigDecimal expected) {
        // Given
        var request = new LoanRequest(RATE_OF_INTEREST, valueOf(principal), null, 12, valueOf(payment), null, null);
        // When
        var result = calculator.calculate(request);
        // Then
        assertThat(result.loan().rateOfInterest()).isEqualTo(expected);
        assertThat(result.loan().months()).isEqualTo(12);
    }

    @Test
    void calculate_whenTotalGiven_usesExactAverageOrShortestQualifyingTerm() {
        // Given — 106620 / 12 = 8885. At 12%, 11 exact payments total less than 106618, 12 exceed it.
        var rate = new LoanRequest(RATE_OF_INTEREST, valueOf(100000), null, 12, null, valueOf(106620), null);
        var term = new LoanRequest(TIME_PERIOD, valueOf(100000), valueOf(12), null, null, valueOf(106618), null);
        var principal = new LoanRequest(PRINCIPAL_AMOUNT, null, ZERO, 12, null, valueOf(100000), null);
        // When
        var solvedRate = calculator.calculate(rate).loan();
        var solvedTerm = calculator.calculate(term).loan();
        var solvedPrincipal = calculator.calculate(principal).loan();
        // Then
        assertThat(solvedRate.rateOfInterest()).isEqualByComparingTo("12.0026");
        assertThat(solvedTerm.months()).isEqualTo(12);
        assertCanonical(8885, solvedTerm.monthlyPayment().doubleValue());
        assertCanonical(100000, solvedPrincipal.principalAmount().doubleValue());
        assertCanonical(8334, solvedPrincipal.monthlyPayment().doubleValue());
    }

    @ParameterizedTest
    @CsvSource({"MONTHLY,1000,107,64582.39,13", "YEARLY,12000,108,57919.05,12", "ONCE,100000,104,111209.70,16"})
    void calculate_whenPayingExtra_keepsPaymentAndEndsSooner(Frequency frequency, long amount, int months,
            double saving, int sooner) {
        // Given
        Extra extra = new Extra(valueOf(amount), frequency, frequency == Frequency.ONCE ? 12 : null);
        var request = tenYearLoan(new Changes(extra, null, null));
        // When
        var result = calculator.calculate(request);
        // Then
        var base = result.loan();
        assertThat(base.months()).isEqualTo(120);
        assertCanonical(12668, base.monthlyPayment().doubleValue());
        assertCanonical(1520078.22, base.totalRepaid().doubleValue());
        assertCanonical(520078.22, base.totalInterest().doubleValue());
        assertCanonical(12586.22, base.lastPayment().doubleValue());
        var change = result.extra().orElseThrow();
        assertCanonical(12668, change.loan().monthlyPayment().doubleValue());
        assertThat(change.loan().months()).isEqualTo(months);
        assertCanonical(saving, change.interestSaved().doubleValue());
        assertThat(change.monthsSaved()).isEqualTo(sooner);
    }

    private static LoanRequest tenYearLoan(Changes changes) {
        return new LoanRequest(EMI, valueOf(1000000), valueOf(9), 120, null, null, changes);
    }

    @Test
    void calculate_whenLengthOrRateChanges_repricesEachIndependently() {
        // Given
        var request = tenYearLoan(new Changes(null, List.of(96, 144), List.of(valueOf(8.5), valueOf(9.5))));
        // When
        var result = calculator.calculate(request);
        // Then
        var rates = result.otherRates();
        assertThat(rates).hasSize(2);
        assertThat(rates.getFirst().loan().months()).isEqualTo(120);
        assertCanonical(12399, rates.getFirst().loan().monthlyPayment().doubleValue());
        assertCanonical(487798.89, rates.getFirst().loan().totalInterest().doubleValue());
        assertCanonical(12940, rates.getLast().loan().monthlyPayment().doubleValue());
        assertCanonical(552751.38, rates.getLast().loan().totalInterest().doubleValue());
        var lengths = result.otherMonths();
        assertThat(lengths).hasSize(2);
        assertThat(lengths.getLast().monthsSaved()).isEqualTo(-24);
        assertCanonical(14651, lengths.getFirst().loan().monthlyPayment().doubleValue());
        assertCanonical(406384.57, lengths.getFirst().loan().totalInterest().doubleValue());
        assertCanonical(11381, lengths.getLast().loan().monthlyPayment().doubleValue());
        assertCanonical(638685.40, lengths.getLast().loan().totalInterest().doubleValue());
    }

    @ParameterizedTest
    @CsvSource({"100000,12,12", "1000000,9,120", "123456.78,7.25,600", "50000,0,17", "100,9,1"})
    void calculate_whenLoanAmortizes_principalPartsReconcileAndBalanceCloses(BigDecimal principal, BigDecimal rate, int months) {
        // Given
        var request = new LoanRequest(EMI, principal, rate, months, null, null, null);
        // When
        var result = calculator.calculate(request);
        // Then
        assertCanonical(principal.doubleValue(), result.schedule().stream().map(Payment::principalRepaid)
                .reduce(ZERO, BigDecimal::add).doubleValue());
        assertCanonical(0, result.schedule().getLast().balance().doubleValue());
        assertCanonical(result.loan().totalRepaid().doubleValue(), result.schedule().stream().map(Payment::amountPaid)
                .reduce(ZERO, BigDecimal::add).doubleValue());
    }

    @Test
    void calculate_whenPaymentsFallShort_refusesNegativeRate() {
        // Given
        var request = new LoanRequest(RATE_OF_INTEREST, valueOf(120000), null, 12, valueOf(9999), null, null);
        // When / Then
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(request)).withMessageContaining("less than principalAmount");
    }

    @Test
    void calculate_whenPaymentOnlyCoversInterest_refusesEndlessLoan() {
        // Given
        var request = new LoanRequest(TIME_PERIOD, valueOf(100000), valueOf(12), null, valueOf(1000), null, null);
        // When / Then
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(request)).withMessageContaining("first month's interest");
    }

    @Test
    void calculate_whenTotalLeavesNoInterest_refusesTotal() {
        // Given
        var request = new LoanRequest(TIME_PERIOD, valueOf(100000), valueOf(12), null, null, valueOf(100000), null);
        // When / Then
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(request)).withMessageContaining("totalRepaid must exceed");
    }

    @Test
    void calculate_whenTermExceedsLimit_refusesInsteadOfTruncating() {
        // Given — 1201 payments even without interest.
        var request = new LoanRequest(TIME_PERIOD, valueOf(120100), ZERO, null, valueOf(100), null, null);
        // When / Then
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(request)).withMessageContaining("1200 months");
    }

    @Test
    void calculate_whenTotalExceedsExactTwelvePayments_needsThirteenMonths() {
        // Given — 12 × 8884.878867… < 106619 < 12 × 8885.
        var request = new LoanRequest(TIME_PERIOD, valueOf(100000), valueOf(12), null, null, valueOf(106619), null);
        // When
        var result = calculator.calculate(request);
        // Then
        assertThat(result.loan().months()).isEqualTo(13);
    }

    @Test
    void calculate_whenPaymentExceedsRateBracket_refusesUnsolvedRate() {
        // Given — even 100% interest can only double the debt in one month.
        var request = new LoanRequest(RATE_OF_INTEREST, valueOf(100), null, 1, valueOf(201), null, null);
        // When / Then
        assertThatIllegalArgumentException().isThrownBy(() -> calculator.calculate(request)).withMessageContaining("100% a month");
    }

    /**
     * By hand: 10,00,000 at 12% a year owes 10,00,000 × 12 / 1,200 = 10,000 in its first month; 12 × 9,999 = 1,19,988 is below 1,20,000;
     * 1,20,100 at 100 a month is 1,201 payments; 100 borrowed for a month at 100% is 200, below 201.
     */
    static Stream<Arguments> refusedLoans() {
        Changes onceInMonth13 = new Changes(new Extra(valueOf(1000), Frequency.ONCE, 13), null, null);
        return Stream.of(
                arguments(new LoanRequest(EMI, null, valueOf(12), 12, null, null, null), Reason.FIELD_MISSING, "principalAmount", null),
                arguments(new LoanRequest(EMI, valueOf(100), null, 12, null, null, null), Reason.FIELD_MISSING, "rateOfInterest", null),
                arguments(new LoanRequest(EMI, valueOf(100), valueOf(12), null, null, null, null), Reason.FIELD_MISSING, "months", null),
                arguments(new LoanRequest(TIME_PERIOD, valueOf(100), valueOf(12), null, null, null, null), Reason.PAYMENT_OR_TOTAL_NEEDED, null, null),
                arguments(new LoanRequest(TIME_PERIOD, valueOf(1000000), valueOf(12), null, valueOf(9000), null, null),
                        Reason.PAYMENT_WITHIN_INTEREST, null, "10000.00"),
                arguments(new LoanRequest(RATE_OF_INTEREST, valueOf(120000), null, 12, valueOf(9999), null, null),
                        Reason.PAYMENTS_BELOW_PRINCIPAL, null, null),
                arguments(new LoanRequest(TIME_PERIOD, valueOf(100000), valueOf(12), null, null, valueOf(100000), null),
                        Reason.TOTAL_WITHOUT_INTEREST, null, "100000"),
                arguments(new LoanRequest(TIME_PERIOD, valueOf(100000), ZERO, null, null, valueOf(100001), null),
                        Reason.TOTAL_NOT_THE_PRINCIPAL, null, null),
                arguments(new LoanRequest(RATE_OF_INTEREST, valueOf(100), null, 1, valueOf(201), null, null), Reason.RATE_TOO_HIGH, null, null),
                arguments(new LoanRequest(TIME_PERIOD, valueOf(120100), ZERO, null, valueOf(100), null, null), Reason.LOAN_TOO_LONG, null, null),
                arguments(new LoanRequest(EMI, valueOf(100000), valueOf(12), 12, null, null, onceInMonth13),
                        Reason.EXTRA_PAYMENT_OUTSIDE_LOAN, null, null));
    }

    @ParameterizedTest
    @MethodSource("refusedLoans")
    void calculate_whenTheLoanCannotBeWorkedOut_givesTheReasonAsACode(LoanRequest request, Reason reason, String field, BigDecimal mustExceed) {
        // When / Then
        assertThat(RefusalFacts.of(() -> calculator.calculate(request)))
                .isEqualTo(new LoanRefusal(reason, Optional.ofNullable(field), Optional.ofNullable(mustExceed)));
    }

    @Test
    void validate_whenLoanOrComparisonsExceedLimits_namesAllThreeFields() {
        // Given
        var changes = new Changes(null, Collections.nCopies(11, 12), Collections.nCopies(11, valueOf(9)));
        var request = new LoanRequest(EMI, valueOf(100000), valueOf(12), 601, null, null, changes);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            // When
            var violations = factory.getValidator().validate(request);
            // Then
            assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("months", "changes.otherMonths", "changes.otherRates");
        }
    }
}
