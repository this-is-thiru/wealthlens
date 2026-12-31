package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Which gifts leave their income the giver's: a spouse's always, a son's wife's from 1-6-1973 (W-968). */
class GiverTaxedGiftsTest {

    private static final LocalDate FROM = LocalDate.of(1973, 6, 1);
    private static final GiverTaxedGifts GIFTS = new GiverTaxedGifts(Set.of("SPOUSE", "SONS_WIFE"), Map.of("SONS_WIFE", FROM));

    @Test
    void isGiversIncome_whenTheRelationIsListed_countsFromItsDate() {
        // When / Then
        assertThat(GIFTS.isGiversIncome("SPOUSE", FROM.minusYears(1))).isTrue();
        assertThat(GIFTS.isGiversIncome("SONS_WIFE", FROM.minusDays(1))).isFalse();
        assertThat(GIFTS.isGiversIncome("SONS_WIFE", FROM)).isTrue();
        assertThat(GIFTS.isGiversIncome("OTHER", FROM)).isFalse();
    }

    @Test
    void constructor_whenNoRelationIsNamedOrADateNamesAnother_refuses() {
        // When / Then
        assertThatIllegalArgumentException().isThrownBy(() -> new GiverTaxedGifts(Set.of(), Map.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new GiverTaxedGifts(Set.of("SPOUSE"), Map.of("OTHER", FROM)));
    }
}
