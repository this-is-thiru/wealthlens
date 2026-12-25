package com.thiru.wealthlens.portfolio.calculator.chit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Credit;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Deferred;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Difference;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.MirrAssumptions;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.MonthlyOverride;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Offset;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Payout;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyResponse.Receipt;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyResponse.XnpvStatus;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The monthly chit projection (MVP): the four independent reference cases, the unexplained gap, the month-end
 * anchor, irregular amounts and the refusals.
 */
@Tag("unit")
class ChitMonthlyCalculatorTest {

    private static final LocalDate FIRST = LocalDate.of(2026, 1, 1);
    private static final LocalDate MATURITY = LocalDate.of(2027, 8, 1);
    private static final BigDecimal BENCHMARK = new BigDecimal("0.08");
    private static final ChitMonthlyCalculator CALCULATOR = new ChitMonthlyCalculator();

    private static ChitMonthlyRequest request(Difference difference) {
        return request(difference, null);
    }

    private static ChitMonthlyRequest request(Difference difference, MirrAssumptions assumptions) {
        return new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST, new BigDecimal("50000"), null,
                new Payout(new BigDecimal("900000"), 10, null), difference, BENCHMARK, FIRST, assumptions);
    }

    @Test
    @DisplayName("case A: a confirmed ₹1,00,000 auction discount reconciles the ₹9,00,000 prize")
    void calculate_whenTheDiscountIsConfirmed_reconcilesAndProjectsCaseA() {
        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request(
                new Difference(new BigDecimal("100000"), null, null, null)));

        // Then
        assertThat(response.schedule()).hasSize(20);
        assertThat(response.schedule().get(9).dueDate()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(response.schedule().get(9).payout()).isEqualTo(RupeeAmount.of("900000"));
        assertThat(response.totals().totalCashPaid()).isEqualTo(RupeeAmount.of("1000000"));
        assertThat(response.totals().totalCashReceived()).isEqualTo(RupeeAmount.of("900000"));
        assertThat(response.totals().nominalNet()).isEqualTo(RupeeAmount.of("-100000"));
        assertThat(response.totals().remainingAfterPayout()).isEqualTo(RupeeAmount.of("500000"));
        assertThat(response.prizeGap().unexplained()).isEqualTo(RupeeAmount.ZERO);
        assertThat(response.conditional()).isFalse();
        assertThat(response.xnpv()).contains(RupeeAmount.of("-92047.99"));
        assertThat(response.xirr().status()).isEqualTo("MIXED_SIGN_CHANGES");
        assertThat(response.mirr()).isEmpty();
    }

    @Test
    @DisplayName("case B: the ₹2,500 credit makes instalment 11 cash ₹47,500")
    void calculate_whenTheCreditIsSupplied_projectsCaseB() {
        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request(new Difference(new BigDecimal("100000"), null,
                null, new Credit(11, new BigDecimal("2500")))));

        // Then
        assertThat(response.schedule().get(10).credit()).isEqualTo(RupeeAmount.of("2500"));
        assertThat(response.schedule().get(10).cashOutflow()).isEqualTo(RupeeAmount.of("47500"));
        assertThat(response.totals().totalCashPaid()).isEqualTo(RupeeAmount.of("997500"));
        assertThat(response.totals().remainingAfterPayout()).isEqualTo(RupeeAmount.of("497500"));
        assertThat(response.xnpv()).contains(RupeeAmount.of("-89703.21"));
    }

    @Test
    @DisplayName("case C: a ₹1,00,000 deferred receipt at maturity closes the prize")
    void calculate_whenTheBalanceIsDeferred_projectsCaseC() {
        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request(new Difference(null,
                new Deferred(new BigDecimal("100000"), MATURITY), null, null)));

        // Then
        assertThat(response.totals().totalCashPaid()).isEqualTo(RupeeAmount.of("1000000"));
        assertThat(response.totals().totalCashReceived()).isEqualTo(RupeeAmount.of("1000000"));
        assertThat(response.totals().nominalNet()).isEqualTo(RupeeAmount.ZERO);
        assertThat(response.totals().remainingAfterPayout()).isEqualTo(RupeeAmount.of("500000"));
        assertThat(response.prizeGap().unexplained()).isEqualTo(RupeeAmount.ZERO);
        assertThat(response.receipts()).containsExactly(
                new Receipt(FIRST.plusMonths(9), RupeeAmount.of("900000")),
                new Receipt(MATURITY, RupeeAmount.of("100000")));
        assertThat(response.schedule().getLast().payout()).isEqualTo(RupeeAmount.of("100000"));
        assertThat(response.xnpv()).contains(RupeeAmount.of("-3503.20"));
    }

    @Test
    @DisplayName("case D: a ₹1,00,000 offset zeroes instalments 11 and 12")
    void calculate_whenTheOffsetIsSupplied_projectsCaseD() {
        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request(new Difference(null, null,
                List.of(new Offset(11, new BigDecimal("50000")), new Offset(12, new BigDecimal("50000"))), null)));

        // Then
        assertThat(response.schedule().get(10).cashOutflow()).isEqualTo(RupeeAmount.ZERO);
        assertThat(response.schedule().get(11).cashOutflow()).isEqualTo(RupeeAmount.ZERO);
        assertThat(response.totals().totalCashPaid()).isEqualTo(RupeeAmount.of("900000"));
        assertThat(response.totals().remainingAfterPayout()).isEqualTo(RupeeAmount.of("400000"));
        assertThat(response.prizeGap().offset()).isEqualTo(RupeeAmount.of("100000"));
        assertThat(response.xnpv()).contains(RupeeAmount.of("1447.51"));
    }

    @Test
    @DisplayName("an unexplained gap leaves the same cash totals and a conditional status")
    void calculate_whenTheGapIsUnexplained_isConditionalWithTheSameTotals() {
        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request(null));

        // Then
        assertThat(response.totals().totalCashPaid()).isEqualTo(RupeeAmount.of("1000000"));
        assertThat(response.totals().nominalNet()).isEqualTo(RupeeAmount.of("-100000"));
        assertThat(response.prizeGap().unexplained()).isEqualTo(RupeeAmount.of("100000"));
        assertThat(response.conditional()).isTrue();
        assertThat(response.warnings()).hasSize(1);
    }

    @Test
    void calculate_whenMirrAssumptionsAreSupplied_returnsARateForMixedCashFlows() {
        // Given
        MirrAssumptions assumptions = new MirrAssumptions(BENCHMARK, BENCHMARK);
        Difference discount = new Difference(new BigDecimal("100000"), null, null, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request(discount, assumptions));

        // Then
        assertThat(response.xirr().status()).isEqualTo("MIXED_SIGN_CHANGES");
        assertThat(response.mirr()).hasValueSatisfying(result -> {
            assertThat(result.status()).isEqualTo(ChitMirr.Status.AVAILABLE);
            assertThat(result.annualRate()).isPresent();
            assertThat(result.fundingRate()).isEqualByComparingTo(BENCHMARK);
            assertThat(result.reinvestmentRate()).isEqualByComparingTo(BENCHMARK);
        });
    }

    @Test
    void calculate_whenMirrIsRequestedWithAnUnexplainedGap_withholdsTheRate() {
        // Given
        MirrAssumptions assumptions = new MirrAssumptions(BENCHMARK, BENCHMARK);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request(null, assumptions));

        // Then
        assertThat(response.xnpv()).isPresent();
        assertThat(response.mirr()).hasValueSatisfying(result -> {
            assertThat(result.status()).isEqualTo(ChitMirr.Status.INCOMPLETE_SETTLEMENT);
            assertThat(result.annualRate()).isEmpty();
        });
    }

    @Test
    @DisplayName("the month-end anchor clamps February and recovers in March")
    void calculate_whenTheAnchorIsTheThirtyFirst_clampsFebruaryAndRecovers() {
        // Given -- 31 January 2026
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 3, null, null,
                LocalDate.of(2026, 1, 31), new BigDecimal("50000"), null,
                new Payout(new BigDecimal("50000"), 1, null), null, null, null, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then
        assertThat(response.schedule()).extracting(ChitMonthlyResponse.Row::dueDate)
                .containsExactly(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31));
    }

    @Test
    @DisplayName("an override replaces one instalment's planned amount and keeps the rest")
    void calculate_whenAnOverrideIsSupplied_replacesOnlyThatInstalment() {
        // Given -- instalment 3 is ₹40,000, and the ₹1,00,000 discount explains the prize
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), List.of(new MonthlyOverride(3, new BigDecimal("40000"))),
                new Payout(new BigDecimal("900000"), 10, null),
                new Difference(new BigDecimal("100000"), null, null, null), BENCHMARK, FIRST, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then -- one ₹10,000-short instalment: 10,00,000 − 10,000 paid
        assertThat(response.schedule().get(2).plannedAmount()).isEqualTo(RupeeAmount.of("40000"));
        assertThat(response.schedule().get(2).cashOutflow()).isEqualTo(RupeeAmount.of("40000"));
        assertThat(response.totals().totalCashPaid()).isEqualTo(RupeeAmount.of("990000"));
    }

    @Test
    @DisplayName("a count that disagrees with the duration is refused")
    void calculate_whenTheCountAndDurationDisagree_isRefused() {
        // Given -- 20 instalments and 1 year 6 months
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, 1, 6, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 10, null), null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.calculate(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not agree with the duration");
    }

    @Test
    @DisplayName("a duplicate, out-of-range or over-target entry is refused")
    void calculate_whenAnEntryIsDuplicatedOutOfRangeOrOverTarget_isRefused() {
        // Given -- two overrides for instalment 3
        ChitMonthlyRequest duplicates = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), List.of(new MonthlyOverride(3, new BigDecimal("40000")),
                        new MonthlyOverride(3, new BigDecimal("41000"))),
                new Payout(new BigDecimal("900000"), 10, null), null, null, null, null);
        ChitMonthlyRequest outOfRange = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), List.of(new MonthlyOverride(21, new BigDecimal("40000"))),
                new Payout(new BigDecimal("900000"), 10, null), null, null, null, null);
        ChitMonthlyRequest overTarget = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 10, null),
                new Difference(null, null, null, new Credit(11, new BigDecimal("60000"))), null, null, null);

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.calculate(duplicates)).hasMessageContaining("two overrides");
        assertThatThrownBy(() -> CALCULATOR.calculate(outOfRange)).hasMessageContaining("outside 1..20");
        assertThatThrownBy(() -> CALCULATOR.calculate(overTarget)).hasMessageContaining("exceeds its planned amount");
    }

    @Test
    @DisplayName("a payout with both a month and a date, or a benchmark at −100%, is refused")
    void calculate_whenThePayoutIsAmbiguousOrTheBenchmarkIsTooLow_isRefused() {
        // Given
        ChitMonthlyRequest ambiguous = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 10, LocalDate.of(2026, 10, 1)),
                null, null, null, null);
        ChitMonthlyRequest badBenchmark = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 10, null), null,
                new BigDecimal("-1"), FIRST, null);

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.calculate(ambiguous))
                .hasMessageContaining("exactly one of a month number or an explicit date");
        assertThatThrownBy(() -> CALCULATOR.calculate(badBenchmark)).hasMessageContaining("above -100%");
    }

    @Test
    @DisplayName("components above the prize basis are refused")
    void calculate_whenTheComponentsExceedThePrize_isRefused() {
        // Given -- the payout ₹9,00,000 plus a ₹2,00,000 discount
        ChitMonthlyRequest request = request(new Difference(new BigDecimal("200000"), null, null, null));

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.calculate(request))
                .hasMessageContaining("exceed the prize basis");
    }

    @Test
    @DisplayName("several irregular amounts and an explicit payout date project together")
    void calculate_whenSeveralOverridesAndAnExplicitPayoutDate_areSupplied() {
        // Given -- instalments 2 and 5 are ₹40,000; the payout is dated 15 October 2026
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), List.of(new MonthlyOverride(2, new BigDecimal("40000")),
                        new MonthlyOverride(5, new BigDecimal("40000"))),
                new Payout(new BigDecimal("900000"), null, LocalDate.of(2026, 10, 15)),
                new Difference(new BigDecimal("100000"), null, null, null), BENCHMARK, FIRST, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then -- two ₹10,000-short instalments; instalments after 15 October are still payable
        assertThat(response.payoutDate()).isEqualTo(LocalDate.of(2026, 10, 15));
        assertThat(response.receipts()).containsExactly(
                new Receipt(LocalDate.of(2026, 10, 15), RupeeAmount.of("900000")));
        assertThat(response.totals().totalCashPaid()).isEqualTo(RupeeAmount.of("980000"));
        assertThat(response.totals().remainingAfterPayout()).isEqualTo(RupeeAmount.of("500000"));
    }

    @Test
    @DisplayName("a payout in the first and in the last month leave the right cash still payable")
    void calculate_whenThePayoutIsFirstOrLast_leavesTheRightCash() {
        // Given -- the payout in month 1, then in month 20
        ChitMonthlyResponse first = CALCULATOR.calculate(new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null,
                null, FIRST, new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 1, null),
                new Difference(new BigDecimal("100000"), null, null, null), BENCHMARK, FIRST, null));
        ChitMonthlyResponse last = CALCULATOR.calculate(new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null,
                null, FIRST, new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 20, null),
                new Difference(new BigDecimal("100000"), null, null, null), BENCHMARK, FIRST, null));

        // Then
        assertThat(first.payoutDate()).isEqualTo(FIRST);
        assertThat(first.schedule().getFirst().payout()).isEqualTo(RupeeAmount.of("900000"));
        assertThat(first.totals().remainingAfterPayout()).isEqualTo(RupeeAmount.of("950000"));
        assertThat(last.payoutDate()).isEqualTo(MATURITY);
        assertThat(last.totals().remainingAfterPayout()).isEqualTo(RupeeAmount.ZERO);
    }

    @Test
    @DisplayName("a leap-day anchor clamps to 28 February in the next non-leap year")
    void calculate_whenTheAnchorIsTheTwentyNinthOfFebruary_clampsInTheNextYear() {
        // Given -- 29 February 2024, thirteen instalments
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("650000"), 13, null, null,
                LocalDate.of(2024, 2, 29), new BigDecimal("50000"), null,
                new Payout(new BigDecimal("50000"), 1, null), null, null, null, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then
        assertThat(response.schedule()).extracting(ChitMonthlyResponse.Row::dueDate)
                .contains(LocalDate.of(2024, 2, 29), LocalDate.of(2024, 3, 29), LocalDate.of(2025, 2, 28));
    }

    @Test
    @DisplayName("a zero benchmark gives the nominal net cash")
    void calculate_whenTheBenchmarkIsZero_givesTheNominalNet() {
        // Given -- the reference chit at a 0% benchmark
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 10, null),
                new Difference(new BigDecimal("100000"), null, null, null), BigDecimal.ZERO, FIRST, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then -- XNPV at 0% is the net cash
        assertThat(response.xnpv()).contains(response.totals().nominalNet());
    }

    @Test
    @DisplayName("a valuation date after some flows still values the whole schedule")
    void calculate_whenTheValuationDateIsAfterTheFirstFlow_stillValues() {
        // Given -- the valuation date is 1 December 2026, after nine instalments; the benchmark is 0
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 10, null),
                new Difference(new BigDecimal("100000"), null, null, null), BigDecimal.ZERO, LocalDate.of(2026, 12, 1), null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then -- at 0% the present value is the net cash, whatever the valuation date
        assertThat(response.xnpv()).contains(response.totals().nominalNet());
    }

    @Test
    void calculate_whenAnEarlyPayoutLeavesAnUnexplainedGap_withholdsTheAnnualRate() {
        // Given
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 1, null),
                null, BENCHMARK, null, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then
        assertThat(response.conditional()).isTrue();
        assertThat(response.xirr().status()).isEqualTo("INCOMPLETE_SETTLEMENT");
        assertThat(response.xirr().annualRate()).isEmpty();
        assertThat(response.xnpvStatus()).isEqualTo(XnpvStatus.AVAILABLE);
    }

    @Test
    void calculate_whenANegativeDiscountWouldHideAnOverpayment_rejectsIt() {
        // Given
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("1000000"), 10, null),
                new Difference(new BigDecimal("-50000"), new Deferred(new BigDecimal("50000"), MATURITY),
                        null, null), null, null, null);

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.calculate(request)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("discount must be non-negative");
    }

    @Test
    void calculate_whenDeferredCashIsDatedBeforeOrOnThePrimaryPayout_rejectsIt() {
        // Given
        Deferred beforePayout = new Deferred(new BigDecimal("100000"), FIRST.plusMonths(8));
        Deferred onPayout = new Deferred(new BigDecimal("100000"), FIRST.plusMonths(9));

        // When / Then
        for (Deferred deferred : List.of(beforePayout, onPayout)) {
            ChitMonthlyRequest request = request(new Difference(null, deferred, null, null));
            assertThatThrownBy(() -> CALCULATOR.calculate(request)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("dated after the primary payout");
        }
    }

    @Test
    void calculate_whenAWithheldPrizeOffsetsAnInstalmentBeforeThePayout_rejectsIt() {
        // Given
        ChitMonthlyRequest request = request(new Difference(null, null, List.of(
                new Offset(1, new BigDecimal("50000")), new Offset(11, new BigDecimal("50000"))), null));

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.calculate(request)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("due before the primary payout");
    }

    @Test
    void calculate_whenTheFirstInstalmentIsZero_usesItsDateToValueTheSchedule() {
        // Given
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), 20, null, null, FIRST,
                new BigDecimal("50000"), List.of(new MonthlyOverride(1, BigDecimal.ZERO)),
                new Payout(new BigDecimal("900000"), 10, null),
                new Difference(new BigDecimal("100000"), null, null, null), BENCHMARK, null, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then -- Case A plus the omitted ₹50,000 at the valuation date.
        assertThat(response.valuationDate()).isEqualTo(FIRST);
        assertThat(response.xnpv()).contains(RupeeAmount.of("-42047.99"));
    }

    @Test
    void calculate_whenDurationYearsWouldOverflowAnInt_refusesNamingTheMaximum() {
        // Given — 357913942 × 12 overflows a signed 32-bit int
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("1000000"), null, 357913942, null, FIRST,
                new BigDecimal("50000"), null, new Payout(new BigDecimal("900000"), 10, null), null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.calculate(request))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at most 1200");
    }

    @Test
    void calculate_whenTheBenchmarkExceedsTheNumericalRange_returnsCashTotalsWithoutXnpv() {
        // Given
        ChitMonthlyRequest request = new ChitMonthlyRequest(new BigDecimal("600000"), 600, null, null, FIRST,
                new BigDecimal("1000"), null, new Payout(new BigDecimal("600000"), 600, null), null,
                new BigDecimal("-0.999999999"), null, null);

        // When
        ChitMonthlyResponse response = CALCULATOR.calculate(request);

        // Then
        assertThat(response.xnpv()).isEmpty();
        assertThat(response.xnpvStatus()).isEqualTo(XnpvStatus.OUTSIDE_NUMERICAL_RANGE);
        assertThat(response.totals().nominalNet()).isEqualTo(RupeeAmount.ZERO);
    }
}
