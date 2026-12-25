package com.thiru.wealthlens.tax.engine.input;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import org.junit.jupiter.api.Test;

/** One year's share of additional salary, as Form No. 39 Part B gives it (Rules 2026 r.73(1) Table Sl. 1; W-089a). */
class AdditionalSalaryShareTest {

    private static final TaxYearId TY_2024_25 = TaxYearId.of(2024);

    @Test
    void taxInItsOwnYear_whenEntered_isTheTaxWithItLessTheTaxWithout() {
        // Given — E = F − G: 1,30,000 − 1,00,000
        AdditionalSalaryShare share = new AdditionalSalaryShare(TY_2024_25, Money.of("200000"), Money.of("100000"),
                Money.of("130000"));

        // When / Then
        assertThat(share.taxInItsOwnYear()).isEqualTo(Money.of("30000"));
    }

    @Test
    void new_whenTheTaxWithTheShareIsBelowTheTaxWithout_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new AdditionalSalaryShare(TY_2024_25, Money.of("200000"), Money.of("100000"),
                        Money.of("90000")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void new_whenTheShareIsNothing_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new AdditionalSalaryShare(TY_2024_25, Money.ZERO, Money.of("100000"),
                        Money.of("100000")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withAdditionalSalaryShares_whenTwoNameTheSameYear_isRefusedNamingIt() {
        // Given
        AdditionalSalaryShare share = new AdditionalSalaryShare(TY_2024_25, Money.of("100000"), Money.of("50000"),
                Money.of("60000"));

        // When / Then
        assertThatThrownBy(() -> EnteredFacts.none().withAdditionalSalaryShares(List.of(share, share)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(TY_2024_25.label());
    }
}
