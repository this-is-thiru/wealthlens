package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The fair-market-value option's base date and cap (2025 s.90(9)(a), (10); 1961 s.55(2)(b)(i); W-088g8). */
class FairMarketValueOptionTest {

    private static final LocalDate BASE_DATE = LocalDate.of(2001, 4, 1);

    private static final FairMarketValueOption CAPPED = new FairMarketValueOption(BASE_DATE, true);

    @ParameterizedTest(name = "valued {0}: {1}")
    @CsvSource({"2001-03-31, false", "2001-04-01, true", "2001-04-02, false"})
    void isValuedOnBaseDate_whenTheValueIsForADay_holdsOnlyForTheBaseDate(LocalDate valuedOn, boolean expected) {
        // Given / When
        boolean valued = CAPPED.isValuedOnBaseDate(valuedOn);

        // Then
        assertThat(valued).isEqualTo(expected);
    }

    @ParameterizedTest(name = "value {0}, stamp-duty value {1}, capped {2}: {3}")
    @CsvSource({
        "2500000, 2000000, true,  2000000",
        "1500000, 2000000, true,  1500000",
        "2500000,        , true,  2500000",
        "2500000, 2000000, false, 2500000"
    })
    void costOf_whenAValueIsTaken_isTheValueNoMoreThanTheStampDutyValueWhereTheRowCaps(String value,
            String stampDutyValue, boolean capped, String expected) {
        // Given
        FairMarketValueOption option = new FairMarketValueOption(BASE_DATE, capped);

        // When
        Money cost = option.costOf(Money.of(value), Optional.ofNullable(stampDutyValue).map(Money::of));

        // Then
        assertThat(cost).isEqualTo(Money.of(expected));
    }

    @Test
    void constructor_whenNoBaseDate_refuses() {
        // Given / When / Then
        assertThatThrownBy(() -> new FairMarketValueOption(null, true)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A fair-market-value row must name the date the value is taken for");
    }
}
