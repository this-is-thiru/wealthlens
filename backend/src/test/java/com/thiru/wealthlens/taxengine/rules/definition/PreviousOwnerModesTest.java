package com.thiru.wealthlens.taxengine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;

/** The modes a previous owner stands for the seller under (W-226): named in the row, never in code. */
class PreviousOwnerModesTest {

    private static final PreviousOwnerModes SHIPPED = new PreviousOwnerModes(Set.of("GIFT", "WILL", "INHERITANCE"));

    @Test
    void isPreviousOwnersFor_whenTheModeIsListed_isTrue() {
        // Given / When / Then
        assertThat(SHIPPED.isPreviousOwnersFor("INHERITANCE")).isTrue();
        assertThat(SHIPPED.isPreviousOwnersFor("GIFT")).isTrue();
        assertThat(SHIPPED.isPreviousOwnersFor("WILL")).isTrue();
    }

    @Test
    void isPreviousOwnersFor_whenTheModeIsNotListed_isFalse() {
        // Given / When / Then
        assertThat(SHIPPED.isPreviousOwnersFor("PURCHASE")).isFalse();
        assertThat(SHIPPED.isPreviousOwnersFor("CORPORATE_ACTION")).isFalse();
    }

    @Test
    void constructor_whenNoModeIsNamed_refuses() {
        // Given / When / Then
        assertThatThrownBy(() -> new PreviousOwnerModes(Set.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at least one acquisition mode");
        assertThatThrownBy(() -> new PreviousOwnerModes(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PreviousOwnerModes(Set.of(" "))).isInstanceOf(IllegalArgumentException.class);
    }
}
