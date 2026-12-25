package com.thiru.wealthlens.tax.engine.rules.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The average rate of tax of Rules 2026 r.73(1) Table Sl. 2 – 5, held unrounded (W-089a1 C4). */
class AverageRateTest {

    @Test
    void of_whenTaxIsChargedOnAnIncome_holdsTheQuotientToTwelveDigits() {
        // When — 5,07,000 / 30,25,000 = 0.16760330578512…
        AverageRate rate = AverageRate.of(Money.of("507000"), Money.of("3025000"));

        // Then
        assertThat(rate.fraction()).isEqualByComparingTo(new BigDecimal("0.167603305785"));
    }

    @Test
    void of_whenNoTaxIsCharged_isNilWhateverTheIncome() {
        // When / Then
        assertThat(AverageRate.of(Money.ZERO, Money.ZERO)).isEqualTo(AverageRate.ZERO);
        assertThat(AverageRate.of(Money.ZERO, Money.of("100000"))).isEqualTo(AverageRate.ZERO);
    }

    @Test
    void of_whenTaxIsChargedOnNoIncome_isRefused() {
        // When / Then
        assertThatThrownBy(() -> AverageRate.of(Money.of("100"), Money.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has no average rate");
    }

    @Test
    void of_whenTheTaxIsNegative_isRefused() {
        // When / Then
        assertThatThrownBy(() -> AverageRate.of(Money.of("-1"), Money.of("100000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot give an average rate");
    }

    @Test
    void new_whenTheFractionIsNegative_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new AverageRate(new BigDecimal("-0.1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nil or more");
    }

    @Test
    void mean_whenThreeRatesAreAveraged_dividesTheirSumByThree() {
        // Given — 0.1, 0.2 and 0.4: 0.7 / 3 = 0.233333333333
        List<AverageRate> rates = List.of(new AverageRate(new BigDecimal("0.1")), new AverageRate(new BigDecimal("0.2")),
                new AverageRate(new BigDecimal("0.4")));

        // When / Then
        assertThat(AverageRate.mean(rates).fraction()).isEqualByComparingTo(new BigDecimal("0.233333333333"));
    }

    @Test
    void mean_whenNoRateIsGiven_isRefused() {
        // When / Then
        assertThatThrownBy(() -> AverageRate.mean(List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one rate");
    }

    @Test
    void excessOver_whenThisRateIsHigher_appliesTheDifferenceRoundingToPaiseOnce() {
        // Given — 0.167603305785 − 0.130434782609 = 0.037168523176; × 9,00,000 = 33,451.6708584
        AverageRate thisYear = new AverageRate(new BigDecimal("0.167603305785"));
        AverageRate earlier = new AverageRate(new BigDecimal("0.130434782609"));

        // When / Then
        assertThat(thisYear.excessOver(earlier, Money.of("900000"))).isEqualTo(Money.of("33451.67"));
    }

    @Test
    void applyTo_whenTheRateIsHeldUnrounded_roundsTheAmountToPaiseOnce() {
        // Given — 0.167603305785 × 9,00,000 = 1,50,842.9752065
        AverageRate rate = new AverageRate(new BigDecimal("0.167603305785"));

        // When / Then
        assertThat(rate.applyTo(Money.of("900000"))).isEqualTo(Money.of("150842.98"));
        assertThat(AverageRate.ZERO.applyTo(Money.of("900000"))).isEqualTo(Money.ZERO);
    }

    @Test
    void excessOver_whenThisRateIsNotHigher_isNil() {
        // Given
        AverageRate rate = new AverageRate(new BigDecimal("0.1"));

        // When / Then
        assertThat(rate.excessOver(rate, Money.of("900000"))).isEqualTo(Money.ZERO);
        assertThat(AverageRate.ZERO.excessOver(rate, Money.of("900000"))).isEqualTo(Money.ZERO);
    }
}
