package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The stamp duty value in place of a land sale's price (2025 s.78(1), (1)(b); 1961 s.50C(1) and its third proviso;
 * W-088g6). A price of 90,00,000 at the Acts' 110 per cent tolerates a value up to 99,00,000, worked by hand in
 * {@code docs/modules/taxplanning.md} §11 (W-088g6). The agreement date's value (2025 s.78(1)(a); 1961 s.50C(1) first and
 * second provisos; W-088g6b): the dates must differ, and a payment must be on or before the agreement in a listed mode.
 */
class DeemedConsiderationTest {

    private static final DeemedConsideration AT_110 = new DeemedConsideration(Rate.percent("110"), Set.of("UPI"));

    private static final Money PRICE = Money.of("9000000");

    private static final LocalDate AGREED_ON = LocalDate.of(2025, 5, 10);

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
        assertThatThrownBy(() -> new DeemedConsideration(Rate.percent("99"), Set.of("UPI")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A deemed consideration needs a tolerance of one hundred per cent or more");
    }

    @Test
    void construct_whenNoPaymentModeIsListed_isRefused() {
        // Given / When / Then
        assertThatThrownBy(() -> new DeemedConsideration(Rate.percent("110"), Set.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("needs the payment modes");
    }

    @Test
    void isAgreementApart_whenTheDatesAreTheSame_isFalse() {
        // Given / When / Then — "are not the same"
        assertThat(AT_110.isAgreementApart(AGREED_ON, AGREED_ON)).isFalse();
        assertThat(AT_110.isAgreementApart(AGREED_ON, AGREED_ON.plusDays(1))).isTrue();
    }

    static Stream<Arguments> payments() {
        return Stream.of(
                Arguments.of(AGREED_ON.minusDays(1), "UPI", true),
                Arguments.of(AGREED_ON, "UPI", true),
                Arguments.of(AGREED_ON.plusDays(1), "UPI", false),
                Arguments.of(AGREED_ON, "CASH", false));
    }

    @ParameterizedTest(name = "paid on {0} by {1} -> {2}")
    @MethodSource("payments")
    void isPaidByAgreement_whenDatedAndPaidSo_countsOnlyOnOrBeforeTheAgreementInAListedMode(LocalDate paidOn, String mode,
            boolean expected) {
        // Given / When / Then — "on or before the date of the agreement", in a listed mode
        assertThat(AT_110.isPaidByAgreement(AGREED_ON, paidOn, mode)).isEqualTo(expected);
    }
}
