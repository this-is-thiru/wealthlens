package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.ProvidentFundPayout;
import com.thiru.wealthlens.tax.engine.input.ProvidentFundPayout.EndOfService;
import com.thiru.wealthlens.tax.engine.input.ProvidentFundPayout.Fund;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.Fixtures;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A provident fund balance paid when employment ended, from the inputs to the bill, on the shipped packs (W-460, D-1555).
 * Every figure is worked by hand in {@code docs/taxplanning-build/plans/W-460.md (tag docs-history-m6)}, beside a salary of 20,00,000 after the
 * 75,000 standard deduction, whose bill in the new regime is 2,08,000 (W-448's plan).
 */
class ProvidentFundPayoutTaxTest {

    private static final TaxCalculator CALCULATOR = new TaxCalculator(
            new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025), TaxYearId.of(2026)))));

    private static final Money BILL_WITHOUT = Money.of("208000");

    private static ComputedTax compute(int year, String regime, ProvidentFundPayout... payouts) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs plain = Fixtures.salaried("2075000", "0", List.of(), Optional.empty());
        return CALCULATOR.compute(new EngineInputs(taxYear, new RegimeCode(regime),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn()), withPayouts(plain.entered(), List.of(payouts)),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(),
                FilingFacts.notYetFurnished(LocalDate.of(year + 1, 7, 31))));
    }

    private static ProvidentFundPayout payout(Fund fund, String paid, int years, EndOfService endedBy, String deducted) {
        return new ProvidentFundPayout(fund, Money.of(paid), Money.ZERO, Money.ZERO, years, endedBy, Money.of(deducted));
    }

    private static ProvidentFundPayout moved(String paid, String toFund, String toPension) {
        return new ProvidentFundPayout(Fund.EPF_SCHEME, Money.of(paid), Money.of(toFund), Money.of(toPension), 3,
                EndOfService.ANY_OTHER_REASON, Money.ZERO);
    }

    @ParameterizedTest(name = "TY {0}, {1}: {2} years, ended by {3} → {4}")
    @CsvSource({
        "2025, NEW_TAX_REGIME, 6, ANY_OTHER_REASON, RET-PF-BALANCE-SERVICE",
        "2026, NEW_TAX_REGIME, 6, ANY_OTHER_REASON, RET-PF-BALANCE-SERVICE",
        "2026, NEW_TAX_REGIME, 5, ANY_OTHER_REASON, RET-PF-BALANCE-SERVICE",
        "2025, NEW_TAX_REGIME, 4, ILL_HEALTH, RET-PF-BALANCE-BEYOND-CONTROL",
        "2026, NEW_TAX_REGIME, 4, EMPLOYER_BUSINESS_CLOSED, RET-PF-BALANCE-BEYOND-CONTROL",
        "2026, NEW_TAX_REGIME, 0, OTHER_CAUSE_BEYOND_CONTROL, RET-PF-BALANCE-BEYOND-CONTROL",
        "2025, FIRST_SCHEDULE_RATES, 6, ANY_OTHER_REASON, RET-PF-BALANCE-SERVICE",
        "2026, FIRST_SCHEDULE_RATES, 6, ANY_OTHER_REASON, RET-PF-BALANCE-SERVICE",
        // five years served and a cause beyond control: one line, by service
        "2026, NEW_TAX_REGIME, 6, ILL_HEALTH, RET-PF-BALANCE-SERVICE",
    })
    void compute_whenTheBalanceIsExcluded_leavesTheBillAndSaysWhy(int year, String regime, int years, EndOfService endedBy,
            String rule) {
        // When
        ComputedTax without = compute(year, regime);
        ComputedTax tax = compute(year, regime, payout(Fund.EPF_SCHEME, "600000", years, endedBy, "0"));

        // Then
        assertThat(tax.figures().totalIncome()).isEqualTo(without.figures().totalIncome());
        assertThat(tax.figures().bill()).isEqualTo(without.figures().bill());
        assertThat(tax.workings().trace()).filteredOn(step -> step.rule().startsWith("RET-PF-")).singleElement()
                .satisfies(step -> {
                    assertThat(step.rule()).isEqualTo(rule);
                    assertThat(step.out()).contains(Money.of("600000"));
                });
    }

    @Test
    void compute_whenTheFundDeductedTaxFromAnExcludedBalance_saysToIncludeItInTheYearsTotal() {
        // When
        ComputedTax tax = compute(2026, "NEW_TAX_REGIME",
                payout(Fund.EPF_SCHEME, "600000", 6, EndOfService.ANY_OTHER_REASON, "60000"));

        // Then — the line only reminds: the credit stays the yearly total's
        assertThat(tax.figures().bill()).isEqualTo(BILL_WITHOUT);
        assertThat(tax.workings().trace()).filteredOn(step -> step.rule().equals("RET-PF-BALANCE-SERVICE")).singleElement()
                .satisfies(step -> assertThat(step.toString()).contains("Include that tax in your total tax deducted"));
    }

    @Test
    void compute_whenTheBalanceWasMovedOn_leavesItOut() {
        // When / Then — all to a new employer's fund; all to the pension scheme
        assertThat(compute(2026, "NEW_TAX_REGIME", moved("0", "300000", "0")).figures().bill()).isEqualTo(BILL_WITHOUT);
        assertThat(compute(2025, "NEW_TAX_REGIME", moved("0", "0", "300000")).figures().bill()).isEqualTo(BILL_WITHOUT);
    }

    @ParameterizedTest(name = "TY {0}, {1}: {2} paid → {3} deducted")
    @CsvSource({
        // 1,20,000 × 10 %
        "2025, EPF_SCHEME, 120000, 12000",
        "2026, EPF_SCHEME, 120000, 12000",
        // exactly 50,000 is deducted from; 49,999 is not, and is still taxable
        "2026, EPF_SCHEME, 50000, 5000",
        "2026, EPF_SCHEME, 49999, 0",
    })
    void compute_whenAnEarlyBalanceIsTaxable_refusesTheYearNamingTheDeduction(int year, Fund fund, String paid,
            String deducted) {
        // Given
        ProvidentFundPayout early = payout(fund, paid, 4, EndOfService.ANY_OTHER_REASON, "0");

        // When / Then
        assertThatThrownBy(() -> compute(year, "NEW_TAX_REGIME", early)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("payout of " + Money.of(paid) + " is taxable")
                .hasMessageContaining("The EPF should deduct " + Money.of(deducted) + " from it");
    }

    @Test
    void compute_whenTwoTaxableBalancesReachTheAmountTogether_countsTheirAggregate() {
        // Given — 30,000 + 30,000 = 60,000, at 10 % = 6,000
        ProvidentFundPayout each = payout(Fund.EPF_SCHEME, "30000", 2, EndOfService.ANY_OTHER_REASON, "0");

        // When / Then
        assertThatThrownBy(() -> compute(2026, "NEW_TAX_REGIME", each, each))
                .hasMessageContaining("The EPF should deduct " + Money.of("6000") + " from it");
    }

    @Test
    void compute_whenAnEmployerTrustPaysATaxableBalance_refusesTheYearWithoutAnEpfFigure() {
        // Given — the trust's deduction is para 10's, worked out from the earlier years (W-623)
        ProvidentFundPayout early = payout(Fund.EMPLOYER_TRUST, "120000", 3, EndOfService.ANY_OTHER_REASON, "0");

        // When / Then
        assertThatThrownBy(() -> compute(2026, "NEW_TAX_REGIME", early)).hasMessageContaining("is taxable")
                .hasMessageNotContaining("The EPF should deduct");
    }

    @Test
    void compute_whenOnlyPartWentToThePensionScheme_isTaxableWhole() {
        // Given — "the entire balance" did not go (2025 Sch. XI Part A para 8(1)(d)): 1,00,000 + 2,00,000
        ProvidentFundPayout split = moved("100000", "0", "200000");

        // When / Then
        assertThatThrownBy(() -> compute(2026, "NEW_TAX_REGIME", split))
                .hasMessageContaining("payout of " + Money.of("300000") + " is taxable");
    }

    @Test
    void compute_whenPartWentToANewEmployersFund_taxesOnlyTheRest() {
        // Given — excluded "to the extent" moved (para 8(1)(c))
        ProvidentFundPayout split = moved("100000", "200000", "0");

        // When / Then
        assertThatThrownBy(() -> compute(2026, "NEW_TAX_REGIME", split))
                .hasMessageContaining("payout of " + Money.of("100000") + " is taxable");
    }

    private static EnteredFacts withPayouts(EnteredFacts e, List<ProvidentFundPayout> payouts) {
        return new EnteredFacts(e.employments(), e.tenancies(), e.leaveTravel(), e.allowanceUses(), e.disabledTransport(),
                e.retirementPayments(), e.accommodations(), e.medicalTreatmentAbroad(), e.vehicles(), e.meals(), e.gifts(),
                e.loans(), e.expenseBenefits(), e.assetsLent(), e.assetsTransferred(), e.householdBenefits(),
                e.childEducation(), e.shareAllotments(), e.employerContributions(), e.retirementFundHistory(),
                e.recognisedFundInterest(), e.qualifyingPayments(), e.lifeInsurancePolicies(), e.healthPayments(),
                e.disabledDependantSupport(), e.specifiedDiseaseTreatment(), e.educationLoanInterest(),
                e.purposeLoanInterest(), e.agniveerCorpusFund(), e.rentDeclaration(), e.donations(), e.houseProperties(),
                e.otherSourceItems(), e.providentFundAccounts(), e.giftsReceived(), e.businessTrustUnits(),
                e.lifePolicyReceipts(), e.claimedLifePolicies(), e.absorptionOrder(), e.houseReinvestments(),
                e.additionalSalaryShares(), e.lumpSumReceipts(), e.houseReinvestmentChargeBacks(), payouts, List.of(), List.of());
    }
}
