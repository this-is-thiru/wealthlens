package com.thiru.wealthlens.tax.engine.rules.temporal;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * An age is reached the day before its anniversary (Prabhu Dayal Sesma v. State of Rajasthan, (1986) 4 SCC 59; CBDT
 * Circular No. 28/2016; W-439). TY 2026-27 ends on 31-3-2027; each expected age is counted by hand from the birth date.
 */
class TemporalContextTest {

    private static final TemporalContext TY_2026_27 = TemporalContext.forTaxYear(TaxYearId.of(2026),
            LocalDate.of(2027, 7, 31));

    @Test
    void ageReached_whenBornOnTheFirstOfApril_isTheAgeOfTheAnniversaryAfterTheYear() {
        // Given — born 1-4-1967: the 60th anniversary is 1-4-2027, so 60 is reached on 31-3-2027
        // When
        int age = TY_2026_27.ageReached(LocalDate.of(1967, 4, 1));

        // Then
        assertThat(age).isEqualTo(60);
    }

    @Test
    void ageReached_whenBornOnTheSecondOfApril_isOneLess() {
        // Given — born 2-4-1967: 60 is reached on 1-4-2027, after the year
        // When
        int age = TY_2026_27.ageReached(LocalDate.of(1967, 4, 2));

        // Then
        assertThat(age).isEqualTo(59);
    }

    @Test
    void ageReached_whenBornOnTheFirstOfAprilEightyYearsBefore_isEighty() {
        // Given — born 1-4-1947: 80 is reached on 31-3-2027
        // When
        int age = TY_2026_27.ageReached(LocalDate.of(1947, 4, 1));

        // Then
        assertThat(age).isEqualTo(80);
    }

    @Test
    void ageReached_whenBornOnTheSecondOfAprilEightyYearsBefore_isSeventyNine() {
        // Given — born 2-4-1947: 80 is reached on 1-4-2027, after the year
        // When
        int age = TY_2026_27.ageReached(LocalDate.of(1947, 4, 2));

        // Then
        assertThat(age).isEqualTo(79);
    }

    @Test
    void ageReached_whenTheBirthdayFallsInsideTheYear_isTheAgeOnThatBirthday() {
        // Given — born 15-11-1966: 60 on 15-11-2026, inside the year
        // When
        int age = TY_2026_27.ageReached(LocalDate.of(1966, 11, 15));

        // Then
        assertThat(age).isEqualTo(60);
    }
}
