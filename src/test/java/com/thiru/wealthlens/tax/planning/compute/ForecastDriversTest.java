package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The forecast's drivers ranked from two traces (W-113a C1a); the figures are the fixtures', not law. */
class ForecastDriversTest {

    @Test
    void ranked_whenFourRulesDiffer_keepsTheThreeLargestDifferencesAndDropsEqualOnes() {
        // Given — differences: OS-INTEREST 1,00,000; DED-SCHEDULE-XV 1,00,000 (a tie); INT-DEFERMENT 2,664; FEE-LATE-RETURN
        // 1,000; the salary equal; the slab and a measure differ but are never compared; the employer's view's own
        // interest, 7,479, is no part of what an employer deducts and is not counted
        ComputedTax onReturn = traced(step("SAL-SALARY-INCLUDES", "INCOME", "1200000"), step("OS-INTEREST", "INCOME", "100000"),
                step("DED-SCHEDULE-XV", "DEDUCTION", "150000"), step("INT-DEFERMENT", "INTEREST", "666"),
                step("INT-DEFERMENT", "INTEREST", "1998"), step("FEE-LATE-RETURN", "FEE", "1000"),
                step("RATE-SLAB-FIRST-SCHEDULE", "TAX", "900000"), step("ADV-LIABILITY", "MEASURE", "148200"));
        ComputedTax inEmployersView = traced(step("SAL-SALARY-INCLUDES", "INCOME", "1200000"),
                step("DED-SCHEDULE-XV", "DEDUCTION", "50000"), step("RATE-SLAB-FIRST-SCHEDULE", "TAX", "5"),
                step("INT-DEFERMENT", "INTEREST", "7479"));

        // When
        List<DraftForecast.Driver> drivers = ForecastDrivers.ranked(onReturn, inEmployersView, rule -> "Name of " + rule);

        // Then — 1,00,000 and 1,00,000 by rule id, then 666 + 1,998 = 2,664; the 1,000 fee is fourth and dropped
        assertThat(drivers).extracting(DraftForecast.Driver::rule)
                .containsExactly("DED-SCHEDULE-XV", "OS-INTEREST", "INT-DEFERMENT");
        assertThat(drivers.get(0).onReturn()).isEqualByComparingTo(Money.of("150000"));
        assertThat(drivers.get(0).inEmployersView()).isEqualByComparingTo(Money.of("50000"));
        assertThat(drivers.get(1).inEmployersView()).isEqualByComparingTo(Money.ZERO);
        assertThat(drivers.get(2).onReturn()).isEqualByComparingTo(Money.of("2664"));
        assertThat(drivers.get(2).kind()).isEqualTo("INTEREST");
        assertThat(drivers.get(2).plainName()).isEqualTo("Name of INT-DEFERMENT");
    }

    @Test
    void ranked_whenOnlyTheEmployerHasALine_ranksItWithNilOnTheReturn() {
        // Given — a deduction the return's regime forbids: 1,50,000 in the employer's view, none on the return
        ComputedTax onReturn = traced(step("SAL-SALARY-INCLUDES", "INCOME", "1200000"));
        ComputedTax inEmployersView = traced(step("SAL-SALARY-INCLUDES", "INCOME", "1200000.00"),
                step("DED-SCHEDULE-XV", "DEDUCTION", "150000"));

        // When
        List<DraftForecast.Driver> drivers = ForecastDrivers.ranked(onReturn, inEmployersView, rule -> "Name of " + rule);

        // Then — 12,00,000 and 12,00,000.00 are equal, so the salary is no driver
        assertThat(drivers).singleElement().satisfies(driver -> {
            assertThat(driver.rule()).isEqualTo("DED-SCHEDULE-XV");
            assertThat(driver.onReturn()).isEqualByComparingTo(Money.ZERO);
            assertThat(driver.inEmployersView()).isEqualByComparingTo(Money.of("150000"));
        });
    }

    private static ComputedTax.Step step(String rule, String kind, String out) {
        return new ComputedTax.Step(1, "node", rule, kind, null, Optional.empty(), Optional.of(Money.of(out)), "");
    }

    private static ComputedTax traced(ComputedTax.Step... steps) {
        return new ComputedTax(new ComputedTax.Provenance("id", "receipt", "2026-27", "FIRST_SCHEDULE_RATES", "fingerprint",
                List.of()), new ComputedTax.Figures(Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO),
                new ComputedTax.Dues(new ComputedTax.AdvanceTax(false, Money.ZERO, List.of(), Optional.empty()), List.of(),
                        List.of()), new ComputedTax.Workings(List.of(steps), List.of(), List.of()));
    }
}
