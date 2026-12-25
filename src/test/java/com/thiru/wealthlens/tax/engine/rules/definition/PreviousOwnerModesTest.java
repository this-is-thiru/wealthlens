package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The modes a previous owner stands for the seller under (W-226, W-453c): named in the row, never in code. */
class PreviousOwnerModesTest {

    private static final LocalDate RECEIVED = LocalDate.of(2019, 8, 1);

    private static final PreviousOwnerModes SHIPPED = new PreviousOwnerModes(Set.of("GIFT", "WILL", "INHERITANCE",
            "DISSOLUTION"), Map.of("DISSOLUTION", LocalDate.of(1987, 4, 1)));

    @Test
    void isPreviousOwnersFor_whenTheModeIsListed_isTrue() {
        // Given / When / Then
        assertThat(SHIPPED.isPreviousOwnersFor("INHERITANCE", RECEIVED)).isTrue();
        assertThat(SHIPPED.isPreviousOwnersFor("GIFT", RECEIVED)).isTrue();
        assertThat(SHIPPED.isPreviousOwnersFor("WILL", RECEIVED)).isTrue();
    }

    @Test
    void isPreviousOwnersFor_whenTheModeIsNotListed_isFalse() {
        // Given / When / Then
        assertThat(SHIPPED.isPreviousOwnersFor("PURCHASE", RECEIVED)).isFalse();
        assertThat(SHIPPED.isPreviousOwnersFor("CORPORATE_ACTION", RECEIVED)).isFalse();
    }

    @Test
    void isPreviousOwnersFor_whenADatedModeIsReceivedBeforeItsDate_isTrue() {
        // Given / When / Then
        assertThat(SHIPPED.isPreviousOwnersFor("DISSOLUTION", LocalDate.of(1987, 3, 31))).isTrue();
    }

    @Test
    void isPreviousOwnersFor_whenADatedModeIsReceivedOnOrAfterItsDate_isFalse() {
        // Given / When / Then
        assertThat(SHIPPED.isPreviousOwnersFor("DISSOLUTION", LocalDate.of(1987, 4, 1))).isFalse();
        assertThat(SHIPPED.isPreviousOwnersFor("DISSOLUTION", RECEIVED)).isFalse();
    }

    @Test
    void constructor_whenNoModeIsNamed_refuses() {
        // Given / When / Then
        assertThatThrownBy(() -> new PreviousOwnerModes(Set.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at least one acquisition mode");
        assertThatThrownBy(() -> new PreviousOwnerModes(null, Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PreviousOwnerModes(Set.of(" "), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructor_whenADateNamesAModeNotListedOrIsMissing_refuses() {
        // Given / When / Then
        assertThatThrownBy(() -> new PreviousOwnerModes(Set.of("GIFT"), Map.of("DISSOLUTION", RECEIVED)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("dates only modes it lists");
        assertThatThrownBy(() -> new PreviousOwnerModes(Set.of("GIFT"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
