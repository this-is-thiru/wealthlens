package com.thiru.wealthlens.taxengine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.money.Rate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The stamp duty value in place of a land sale's price (2025 s.78(1), (1)(b); 1961 s.50C(1) and its third proviso;
 * W-088g6). A price of 90,00,000 at the Acts' 110 per cent tolerates a value up to 99,00,000, worked by hand in
 * {@code docs/modules/taxplanning.md} §11 (W-088g6).
 */
class DeemedConsiderationTest {

    private static final DeemedConsideration AT_110 = new DeemedConsideration(Rate.percent("110"));

    private static final Money PRICE = Money.of("9000000");

    static Stream<Arguments> values() {
        return Stream.of(
                Arguments.of("8000000", "9000000"),
                Arguments.of("9900000", "9000000"),
                Arguments.of("9900001", "9900001"),
                Arguments.of("10000000", "10000000"));
    }

    @ParameterizedTest(name = "stamp duty value {0} -> full value {1}")
    @MethodSource("values")
    void fullValue_whenComparedWithThePrice_takesTheValueOnlyAboveTheTolerance(String value, String expected) {
        // Given / When
        Money fullValue = AT_110.fullValue(PRICE, Money.of(value));

        // Then — below the price, and up to 110 per cent of it ("does not exceed"), the price stands
        assertThat(fullValue).isEqualTo(Money.of(expected));
    }

    @Test
    void construct_whenTheToleranceIsBelowTheWholePrice_isRefused() {
        // Given / When / Then
        assertThatThrownBy(() -> new DeemedConsideration(Rate.percent("99")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A deemed consideration needs a tolerance of one hundred per cent or more");
    }
}
