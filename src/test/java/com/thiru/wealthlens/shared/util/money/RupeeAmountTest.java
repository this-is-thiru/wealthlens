package com.thiru.wealthlens.shared.util.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The exact rupee amount: paise exactness, value equality, the one rounding boundary and the size limit. */
@Tag("unit")
class RupeeAmountTest {

    @Test
    @DisplayName("a whole or one-decimal amount normalises to paise")
    void of_whenTheAmountIsWholeOrOneDecimal_normalisesToPaise() {
        // When / Then
        assertThat(RupeeAmount.of("10").toString()).isEqualTo("10.00");
        assertThat(RupeeAmount.of("10.5").toString()).isEqualTo("10.50");
    }

    @Test
    @DisplayName("two routes to one amount are equal, whatever their scale")
    void equals_whenTheScaleDiffers_isEqualByValue() {
        // When / Then -- exact equality, deliberately: that is the property the type buys
        assertThat(RupeeAmount.of("145.38")).isEqualTo(RupeeAmount.of("145.380"));
        assertThat(RupeeAmount.of("10")).isEqualTo(RupeeAmount.of("10.00"));
        assertThat(RupeeAmount.of("10.500")).isEqualTo(RupeeAmount.of("10.50"));
    }

    @Test
    @DisplayName("more than two decimals is refused, never rounded")
    void of_whenMoreThanTwoDecimals_isRefused() {
        // When / Then
        assertThatThrownBy(() -> RupeeAmount.of("10.555"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("10.555");
        assertThatThrownBy(() -> RupeeAmount.of("0.005")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the limit is accepted and one paisa above it is refused")
    void of_whenAtOrAboveTheLimit_refusesOnlyTheAbove() {
        // Given -- the limit is ₹99,99,99,99,999.99
        // When / Then
        assertThat(RupeeAmount.of("99999999999.99")).isNotNull();
        assertThatThrownBy(() -> RupeeAmount.of("100000000000.00"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most");
    }

    @Test
    @DisplayName("an enormous exponent or scale is refused at once with a short message")
    void of_whenTheExponentOrScaleIsEnormous_refusesAtOnceWithAShortMessage() {
        // When / Then — no arithmetic may expand either number before its size and scale are refused
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
            assertThatThrownBy(() -> RupeeAmount.of("1e20000000"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .satisfies(error -> {
                        assertThat(error.getMessage()).contains("at most");
                        assertThat(error.getMessage().length()).isLessThan(120);
                    });
            assertThatThrownBy(() -> RupeeAmount.of("1e-50000000"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .satisfies(error -> {
                        assertThat(error.getMessage()).contains("more than two decimals");
                        assertThat(error.getMessage().length()).isLessThan(120);
                    });
        });
    }

    @Test
    @DisplayName("adding paise does not drift")
    void plus_whenAccumulatingPaise_doesNotDrift() {
        // Given
        RupeeAmount running = RupeeAmount.ZERO;

        // When
        for (int i = 0; i < 10; i++) {
            running = running.plus(RupeeAmount.of("0.10"));
        }

        // Then
        assertThat(running).isEqualTo(RupeeAmount.of("1.00"));
    }

    @Test
    @DisplayName("a whole multiplier is exact and a fractional one rounds once, half up")
    void times_whenTheMultiplierIsWholeOrFractional_isExactOrRoundsOnce() {
        // When / Then -- 20 instalments of ₹50,000 is the ₹10,00,000 prize basis
        assertThat(RupeeAmount.of("50000").times(20)).isEqualTo(RupeeAmount.of("1000000.00"));
        assertThat(RupeeAmount.of("100").times(new BigDecimal("0.333"))).isEqualTo(RupeeAmount.of("33.30"));
    }

    @Test
    @DisplayName("a computed value rounds once to paise")
    void rounded_whenAComputedValue_roundsToPaise() {
        // When / Then
        assertThat(RupeeAmount.rounded(-92047.98892354359)).isEqualTo(RupeeAmount.of("-92047.99"));
        assertThat(RupeeAmount.rounded(0.005)).isEqualTo(RupeeAmount.of("0.01"));
    }

    @Test
    @DisplayName("sign and comparison read the amount")
    void signAndComparison_whenTheAmountIsRead_reportsSignAndOrder() {
        // When / Then
        assertThat(RupeeAmount.ZERO.isZero()).isTrue();
        assertThat(RupeeAmount.of("-1").isNegative()).isTrue();
        assertThat(RupeeAmount.of("1").isPositive()).isTrue();
        assertThat(RupeeAmount.of("2").isGreaterThan(RupeeAmount.of("1"))).isTrue();
        assertThat(RupeeAmount.of("1").isLessThan(RupeeAmount.of("2"))).isTrue();
        assertThat(RupeeAmount.of("-5").abs()).isEqualTo(RupeeAmount.of("5"));
        assertThat(RupeeAmount.of("5").negate()).isEqualTo(RupeeAmount.of("-5"));
    }

    @Test
    void roundedUpToRupee_whenThereAreAnyPaise_raisesToTheNextRupee() {
        // Given: an unrounded payment and one already whole
        BigDecimal payment = new BigDecimal("8884.878867");
        BigDecimal whole = new BigDecimal("8885");

        // When / Then
        assertThat(RupeeAmount.roundedUpToRupee(payment)).isEqualTo(RupeeAmount.of("8885"));
        assertThat(RupeeAmount.roundedUpToRupee(whole)).isEqualTo(RupeeAmount.of("8885"));
    }
}
