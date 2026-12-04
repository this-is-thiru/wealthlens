package com.thiru.wealthlens.taxengine.input;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.input.HouseReinvestmentChargeBack.Event;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What an entered charge-back refuses (W-088i3). */
class HouseReinvestmentChargeBackTest {

    private static final LocalDate DAY = LocalDate.of(2024, 9, 1);

    private static HouseReinvestmentChargeBack entry(LocalDate eventOn, Money notCharged, String assetKind) {
        return new HouseReinvestmentChargeBack(DAY, DAY, Event.OTHER_HOUSE_PURCHASED, eventOn, notCharged, assetKind,
                "PAID", "PAID", "PURCHASE");
    }

    @Test
    void new_whenEveryFactIsGiven_keepsThem() {
        // When
        HouseReinvestmentChargeBack entry = entry(DAY.plusYears(1), Money.of("100"), "EQUITY");

        // Then
        assertThat(entry.notCharged()).isEqualTo(Money.of("100"));
        assertThat(entry.assetKind()).isEqualTo("EQUITY");
    }

    @Test
    void new_whenADateIsMissing_isRefused() {
        // When / Then
        assertThatThrownBy(() -> entry(null, Money.of("100"), "EQUITY"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("needs the transfer's date");
    }

    @Test
    void new_whenTheAmountIsNegative_isRefused() {
        // When / Then
        assertThatThrownBy(() -> entry(DAY, Money.of("-1"), "EQUITY"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("may not be negative");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void new_whenTheAssetKindIsBlank_isRefused(String kind) {
        // When / Then
        assertThatThrownBy(() -> entry(DAY, Money.of("100"), kind))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("original asset's kind");
    }

    @Test
    void new_whenTheAssetKindIsNull_isRefused() {
        // When / Then
        assertThatThrownBy(() -> entry(DAY, Money.of("100"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("original asset's kind");
    }
}
