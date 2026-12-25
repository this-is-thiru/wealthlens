package com.thiru.wealthlens.portfolio.calculator.chit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.thiru.wealthlens.portfolio.calculator.chit.ChitXirr.Interpretation;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The one-sign-change solve and its statuses (MVP): a return, a financing cost, zero, mixed and one sign. */
@Tag("unit")
class ChitXirrTest {

    private static final LocalDate START = LocalDate.of(2026, 1, 1);

    private static ChitXirr.Flow flow(LocalDate date, String amount) {
        return new ChitXirr.Flow(date, RupeeAmount.of(amount));
    }

    @Test
    @DisplayName("₹1,00,000 paid and ₹1,10,000 received exactly 365 days later is 10%")
    void solve_whenAConventionalInvestment_isTenPerCent() {
        // When
        ChitXirr.Result result = ChitXirr.solve(List.of(flow(START, "-100000"), flow(START.plusDays(365), "110000")));

        // Then
        assertThat(result.status()).isEqualTo("UNIQUE_RATE");
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(0.1, within(1e-9)));
        assertThat(result.interpretation()).contains(Interpretation.INVESTMENT_RETURN);
    }

    @Test
    @DisplayName("the reversed sign is a 10% financing cost")
    void solve_whenTheSignsAreReversed_isTenPerCent() {
        // When
        ChitXirr.Result result = ChitXirr.solve(List.of(flow(START, "100000"), flow(START.plusDays(365), "-110000")));

        // Then
        assertThat(result.status()).isEqualTo("UNIQUE_RATE");
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(0.1, within(1e-9)));
        assertThat(result.interpretation()).contains(Interpretation.FINANCING_COST);
    }

    @Test
    void solve_whenTheFirstDayNetsToZero_usesTheNextNonZeroDayForTheInterpretation() {
        // Given
        LocalDate advance = START.plusDays(1);
        List<ChitXirr.Flow> flows = List.of(flow(START, "-50"), flow(advance.plusDays(365), "-110"),
                flow(START, "50"), flow(advance, "100"));

        // When
        ChitXirr.Result result = ChitXirr.solve(flows);

        // Then
        assertThat(result.status()).isEqualTo("UNIQUE_RATE");
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(0.1, within(1e-9)));
        assertThat(result.interpretation()).contains(Interpretation.FINANCING_COST);
    }

    @Test
    @DisplayName("equal flows a year apart are a 0% rate")
    void solve_whenTheFlowsAreEqual_isZeroPerCent() {
        // When
        ChitXirr.Result result = ChitXirr.solve(List.of(flow(START, "-100000"), flow(START.plusDays(365), "100000")));

        // Then
        assertThat(result.status()).isEqualTo("UNIQUE_RATE");
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(0.0, within(1e-9)));
        assertThat(result.interpretation()).contains(Interpretation.INVESTMENT_RETURN);
    }

    @Test
    @DisplayName("a sequence with two sign changes is not verified")
    void solve_whenTheSignsChangeTwice_isMixed() {
        // When -- ₹1,00,000 out, ₹2,30,000 in, ₹1,32,000 out: the reference's two-root case
        ChitXirr.Result result = ChitXirr.solve(List.of(flow(START, "-100000"), flow(START.plusDays(365), "230000"),
                flow(START.plusDays(730), "-132000")));

        // Then
        assertThat(result.status()).isEqualTo("MIXED_SIGN_CHANGES");
        assertThat(result.annualRate()).isEmpty();
        assertThat(result.interpretation()).isEmpty();
    }

    @Test
    @DisplayName("flows all of one sign have no finite rate")
    void solve_whenEveryFlowHasTheSameSign_isNoFiniteRate() {
        // When
        ChitXirr.Result result = ChitXirr.solve(List.of(flow(START, "-100000"), flow(START.plusDays(365), "-50000")));

        // Then
        assertThat(result.status()).isEqualTo("NO_FINITE_RATE");
    }

    @Test
    @DisplayName("fewer than two non-zero days is not enough data")
    void solve_whenThereIsOneFlow_isNotEnoughData() {
        // When
        ChitXirr.Result result = ChitXirr.solve(List.of(flow(START, "-100000")));

        // Then
        assertThat(result.status()).isEqualTo("INSUFFICIENT_DATA");
    }

    @Test
    @DisplayName("an extreme high rate is still solved")
    void solve_whenTheRateIsExtreme_isSolved() {
        // When -- ₹1,00,000 becomes ₹1,00,00,000 in a year: 9,900%
        ChitXirr.Result result = ChitXirr.solve(List.of(flow(START, "-100000"), flow(START.plusDays(365), "10000000")));

        // Then
        assertThat(result.status()).isEqualTo("UNIQUE_RATE");
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(99.0, within(1e-6)));
    }

    @Test
    @DisplayName("a rate near −100% is still solved")
    void solve_whenTheRateIsNearMinusOne_isSolved() {
        // When -- ₹1,00,000 becomes ₹100 in a year: −99.9%
        ChitXirr.Result result = ChitXirr.solve(List.of(flow(START, "-100000"), flow(START.plusDays(365), "100")));

        // Then
        assertThat(result.status()).isEqualTo("UNIQUE_RATE");
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(-0.999, within(1e-9)));
        assertThat(result.interpretation()).contains(Interpretation.INVESTMENT_RETURN);
    }

    @Test
    void solve_whenLongDatedFlowsWouldOverflowTheRateBracket_verifiesTheEqualCashFlows() {
        // Given -- one change of sign and nominal cash sums to zero, so zero is the unique rate.
        var flows = List.of(flow(START, "-100000"), flow(START.plusDays(36_500), "-100000"),
                flow(START.plusDays(36_865), "200000"));

        // When
        ChitXirr.Result result = ChitXirr.solve(flows);

        // Then
        assertThat(result.status()).isEqualTo("UNIQUE_RATE");
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(0, within(1e-10)));
    }
}
