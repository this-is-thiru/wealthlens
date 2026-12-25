package com.thiru.wealthlens.tax.engine.input;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack.DepositUse;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack.Event;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What an entered charge-back refuses (W-088i3). */
class HouseReinvestmentChargeBackTest {

    private static final LocalDate DAY = LocalDate.of(2024, 9, 1);

    private static HouseReinvestmentChargeBack entry(LocalDate eventOn, Money notCharged, String assetKind) {
        return new HouseReinvestmentChargeBack(DAY, Optional.of(DAY), Event.OTHER_HOUSE_PURCHASED, eventOn, notCharged, assetKind,
                "PAID", "PAID", "PURCHASE", Optional.empty());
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

    private static HouseReinvestmentChargeBack deposit(Event event, Optional<DepositUse> use) {
        return new HouseReinvestmentChargeBack(DAY, Optional.empty(), event, DAY.plusYears(3), Money.of("100"), "EQUITY",
                "PAID", "PAID", "PURCHASE", use);
    }

    @Test
    void new_whenADepositsPeriodEnds_needsNoHouse() {
        // When — s.86(4): the money may never have gone into a house (W-088i2)
        HouseReinvestmentChargeBack entry = deposit(Event.DEPOSIT_PERIOD_ENDED,
                Optional.of(new DepositUse(Money.of("100"), Money.of("200"), Money.ZERO)));

        // Then
        assertThat(entry.newAssetOn()).isEmpty();
    }

    @Test
    void new_whenADepositsPeriodEndsWithoutItsUse_isRefused() {
        // When / Then
        assertThatThrownBy(() -> deposit(Event.DEPOSIT_PERIOD_ENDED, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A deposit's use is given for");
    }

    @Test
    void new_whenAnotherEventGivesADepositsUse_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new HouseReinvestmentChargeBack(DAY, Optional.of(DAY), Event.OTHER_HOUSE_PURCHASED, DAY,
                Money.of("100"), "EQUITY", "PAID", "PAID", "PURCHASE",
                Optional.of(new DepositUse(Money.of("100"), Money.of("200"), Money.ZERO))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("for no other event");
    }

    @Test
    void new_whenTheAmountNotChargedExceedsTheGain_isRefused() {
        // When / Then
        assertThatThrownBy(() -> deposit(Event.DEPOSIT_PERIOD_ENDED,
                Optional.of(new DepositUse(Money.of("99"), Money.of("200"), Money.ZERO))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("may not exceed the gain");
    }

    @Test
    void new_whenTheNetConsiderationIsNil_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new DepositUse(Money.of("99"), Money.ZERO, Money.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a net consideration above nil");
    }
}
