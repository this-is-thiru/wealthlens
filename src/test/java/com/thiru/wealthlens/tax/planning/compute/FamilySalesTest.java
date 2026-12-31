package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Figures;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Person;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Sales;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Seller;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FamilySalesTest {
    private static Seller seller(String name, String value, String charges) {
        Money proceeds = Money.of(value);
        Money cost = Money.of(charges);
        return new Seller(new Person(name, name), Optional.of(new Figures(proceeds, cost, true, Money.ZERO,
                proceeds.minus(cost), Money.ZERO)), Optional.empty());
    }

    @Test
    void rank_whenValuesDiffer_countsTheLeadOnTheSmallerValueWithoutRounding() {
        // Given — 40 on 2,000 costs more in total but only 20 per 1,000.
        Seller large = seller("Asha", "2000", "40");
        Seller small = seller("Ravi", "1000", "30");

        // When
        Sales counted = FamilySales.rank(List.of(small, large));
        Sales below = FamilySales.rank(List.of(small, seller("Asha", "2000", "40.01")));

        // Then — a lead of 10 counts, 9.995 does not.
        assertThat(counted.best()).isEqualTo(Optional.of(large.person()));
        assertThat(counted.choices()).containsExactly(large, small);
        assertThat(below.best()).isEmpty();
        assertThat(below.says()).isPresent();
    }
}
