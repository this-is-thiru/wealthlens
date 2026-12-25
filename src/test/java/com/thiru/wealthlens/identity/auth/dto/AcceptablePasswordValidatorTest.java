package com.thiru.wealthlens.identity.auth.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * A new password's length, counted in Unicode code points (W-380f; NIST SP 800-63B, Sec. 3.1.1.2 items 1, 2 and 4). The emoji
 * U+1F512 is one code point and two UTF-16 units, so a count of {@code String.length()} would get the cases with it wrong.
 */
@Tag("unit")
class AcceptablePasswordValidatorTest {

    private static final AcceptablePasswordValidator VALIDATOR = new AcceptablePasswordValidator();
    private static final String LOCK = new String(Character.toChars(0x1F512));

    @Test
    void isValid_whenFourteenCodePoints_refuses() {
        // Given
        String password = "a".repeat(14);

        // When / Then
        assertThat(VALIDATOR.isValid(password, null)).isFalse();
    }

    @Test
    void isValid_whenFifteenCodePoints_accepts() {
        // Given
        String password = "a".repeat(15);

        // When / Then
        assertThat(VALIDATOR.isValid(password, null)).isTrue();
    }

    @Test
    void isValid_whenSixtyFourCodePoints_accepts() {
        // Given
        String password = "a".repeat(64);

        // When / Then
        assertThat(VALIDATOR.isValid(password, null)).isTrue();
    }

    @Test
    void isValid_whenSixtyFiveCodePoints_refuses() {
        // Given
        String password = "a".repeat(65);

        // When / Then
        assertThat(VALIDATOR.isValid(password, null)).isFalse();
    }

    @Test
    void isValid_whenFifteenCodePointsInSixteenUnits_accepts() {
        // Given — 14 letters and the emoji: 15 code points, 16 UTF-16 units
        String password = "a".repeat(14) + LOCK;

        // When / Then
        assertThat(password).hasSize(16);
        assertThat(VALIDATOR.isValid(password, null)).isTrue();
    }

    @Test
    void isValid_whenFourteenCodePointsInFifteenUnits_refuses() {
        // Given — 13 letters and the emoji: 14 code points, 15 UTF-16 units
        String password = "a".repeat(13) + LOCK;

        // When / Then
        assertThat(password).hasSize(15);
        assertThat(VALIDATOR.isValid(password, null)).isFalse();
    }

    @Test
    void isValid_whenSixtyFourCodePointsInSixtyFiveUnits_accepts() {
        // Given — 63 letters and the emoji
        String password = "a".repeat(63) + LOCK;

        // When / Then
        assertThat(VALIDATOR.isValid(password, null)).isTrue();
    }

    @Test
    void isValid_whenNull_leavesItToNotBlank() {
        // When / Then
        assertThat(VALIDATOR.isValid(null, null)).isTrue();
    }
}
