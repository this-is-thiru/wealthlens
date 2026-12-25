package com.thiru.wealthlens.tax.engine.optimise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Hand-worked expected values for W-324 C2a on TY 2026-27 {@code FIRST_SCHEDULE_RATES}: basic 10,00,000 + HRA 4,00,000 →
 * standard deduction 50,000, total income 13,50,000, marginal rate 30% + 4% cess = 31.2%.
 */
class OmittedIncomePricingTest {

    private static final TaxYearId YEAR = TaxYearId.of(2026);
    private static final TaxLaw LAW = new TaxLaw(
            ShippedRulePacks.compile("rulepacks", ClasspathRulePackProvider.shippedYears("rulepacks")));
    private static final TaxOptimiser OPTIMISER = new TaxOptimiser(LAW);

    private static EngineInputs oldRegimeInputs() {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        Employment pay = new Employment(List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("1000000")),
                new SalaryComponent(new ComponentCode("HRA"), Money.of("400000"))), false, EmployerKind.OTHER, false,
                Optional.empty());
        return new EngineInputs(YEAR, new RegimeCode("FIRST_SCHEDULE_RATES"), plain.temporal(),
                EnteredFacts.none().withEmployments(List.of(pay)), plain.assessee(), plain.family(), plain.ledgers(),
                plain.elections(), plain.capitalGains(), plain.filing());
    }

    @Test
    void price_whenDividendIsOmitted_measuresExactTaxIncrease() {
        // Given — 10,000 dividend at 30% + 4% cess = 3,120
        Money worth = OPTIMISER.priceOmittedIncome(oldRegimeInputs(), OtherSourceKind.DIVIDEND, Money.of("10000"));

        // Then
        assertThat(worth).isEqualTo(Money.of("3120"));
    }

    @Test
    void price_whenSavingsInterestIsOmittedInOldRegime_appliesSection153Deduction() {
        // Given — 20,000 savings interest: s.153 deducts 10,000, taxable rises 10,000 → 3,120
        Money aboveCap = OPTIMISER.priceOmittedIncome(oldRegimeInputs(), OtherSourceKind.SAVINGS_DEPOSIT_INTEREST,
                Money.of("20000"));
        // 8,000 savings interest: wholly covered by s.153 → 0
        Money withinCap = OPTIMISER.priceOmittedIncome(oldRegimeInputs(), OtherSourceKind.SAVINGS_DEPOSIT_INTEREST,
                Money.of("8000"));

        // Then
        assertThat(aboveCap).isEqualTo(Money.of("3120"));
        assertThat(withinCap).isEqualTo(Money.ZERO);
    }

    @Test
    void price_whenNothingIsOmitted_refusesRatherThanAnsweringNil() {
        // When / Then — nil or negative is a mistyped entry, not an amount to price (W-489c C5)
        assertThatThrownBy(() -> OPTIMISER.priceOmittedIncome(oldRegimeInputs(), OtherSourceKind.DIVIDEND, Money.ZERO))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("above nil");
        assertThatThrownBy(() -> OPTIMISER.priceOmittedIncome(oldRegimeInputs(), OtherSourceKind.DIVIDEND, Money.of("-1")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("above nil");
        assertThatThrownBy(() -> OPTIMISER.priceOmittedIncome(oldRegimeInputs(), OtherSourceKind.DIVIDEND, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("above nil");
    }
}
