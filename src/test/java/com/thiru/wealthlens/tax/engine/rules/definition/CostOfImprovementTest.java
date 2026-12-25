package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Which improvements count: spending "on or after" the floor date (2025 s.90(1)(b)(i); 1961 s.55(1)(b)(2)(i); W-088g7),
 * so the floor date itself counts and the day before it does not.
 */
class CostOfImprovementTest {

    private static final CostOfImprovement FROM_1_APRIL_2001 = new CostOfImprovement(LocalDate.of(2001, 4, 1));

    @ParameterizedTest(name = "{0} counts: {1}")
    @CsvSource({
        "1999-06-01, false",
        "2001-03-31, false",
        "2001-04-01, true",
        "2018-09-15, true"
    })
    void counts_whenAnImprovementIsDated_countsFromTheFloorDateOn(LocalDate improvedOn, boolean expected) {
        // Given / When
        boolean counts = FROM_1_APRIL_2001.counts(improvedOn);

        // Then
        assertThat(counts).isEqualTo(expected);
    }

    @Test
    void new_whenTheFloorDateIsMissing_refuses() {
        // Given / When / Then
        assertThatThrownBy(() -> new CostOfImprovement(null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A cost-of-improvement row must name the date spending counts from");
    }
}
