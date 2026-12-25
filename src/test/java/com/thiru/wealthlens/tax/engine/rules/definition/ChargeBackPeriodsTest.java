package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.definition.ChargeBackPeriods.Anchor;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeBackPeriods.Period;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What a charge-back row's periods hold and refuse (W-088i3). */
class ChargeBackPeriodsTest {

    private static final Period PURCHASE = new Period("OTHER_HOUSE_PURCHASED", Anchor.ORIGINAL_TRANSFER, 24);

    @Test
    void periodFor_whenTheEventIsNamed_returnsItsPeriod() {
        // Given
        ChargeBackPeriods periods = new ChargeBackPeriods(List.of(PURCHASE));

        // When / Then
        assertThat(periods.periodFor("OTHER_HOUSE_PURCHASED")).contains(PURCHASE);
        assertThat(periods.periodFor("NEW_HOUSE_TRANSFERRED")).isEmpty();
    }

    @Test
    void new_whenNoPeriodIsGiven_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new ChargeBackPeriods(List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at least one period");
        assertThatThrownBy(() -> new ChargeBackPeriods(null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at least one period");
    }

    @Test
    void new_whenAnEventIsNamedTwice_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new ChargeBackPeriods(List.of(PURCHASE,
                new Period("OTHER_HOUSE_PURCHASED", Anchor.NEW_HOUSE, 36))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("twice");
    }

    @Test
    void newPeriod_whenAnyPartIsMissingOrNotPositive_isRefused() {
        // When / Then
        String refused = "needs an event, the date it runs from and positive months";
        assertThatThrownBy(() -> new Period(null, Anchor.NEW_HOUSE, 36))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(refused);
        assertThatThrownBy(() -> new Period(" ", Anchor.NEW_HOUSE, 36))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(refused);
        assertThatThrownBy(() -> new Period("NEW_HOUSE_TRANSFERRED", null, 36))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(refused);
        assertThatThrownBy(() -> new Period("NEW_HOUSE_TRANSFERRED", Anchor.NEW_HOUSE, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(refused);
    }
}
