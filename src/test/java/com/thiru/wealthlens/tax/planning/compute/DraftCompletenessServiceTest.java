package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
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
 * Completeness ranked by measured worth (W-115, D-670), worked by hand from the TY 2026-27 rows: standard deduction
 * ₹50,000; slabs nil to 2,50,000, 5 % to 5,00,000, 20 % to 10,00,000, 30 % above; cess 4 %. Basic 10,00,000 and HRA
 * 4,00,000 with no rent and nothing paid make an income of 13,50,000, so every rupee of room below 3,50,000 saves 30 % with
 * cess on it, 31.2 %: Schedule XV 1,50,000 → 46,800; own NPS 50,000 → 15,600; the assessee's health cover 25,000 → 7,800.
 * Rent exempts the whole allowance: 2,26,200 less 1,06,600 is 1,19,600 ({@code RentRoomPricingTest}).
 */
class DraftCompletenessServiceTest {

    private static final TaxLaw LAW = new TaxLaw(
            ShippedRulePacks.compile("rulepacks", ClasspathRulePackProvider.shippedYears("rulepacks")));
    private static final TaxOptimiser OPTIMISER = new TaxOptimiser(LAW);

    private static final DraftCompletenessService SERVICE = new DraftCompletenessService(null, null, LAW, OPTIMISER, null, null);

    static EngineInputs inputs(String regime) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        Employment pay = new Employment(List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("1000000")),
                new SalaryComponent(new ComponentCode("HRA"), Money.of("400000"))), false, EmployerKind.OTHER, false,
                Optional.empty());
        return new EngineInputs(TaxYearId.of(2026), new RegimeCode(regime), plain.temporal(),
                EnteredFacts.none().withEmployments(List.of(pay)), plain.assessee(), plain.family(), plain.ledgers(),
                plain.elections(), plain.capitalGains(), plain.filing());
    }

    @Test
    void items_whenNothingIsEnteredInTheOldRegime_ranksEachByTheTaxItSaves() {
        // Given
        EngineInputs inputs = inputs("FIRST_SCHEDULE_RATES");

        // When
        List<DraftCompleteness.Item> items = SERVICE.items(inputs);

        // Then
        assertThat(items).containsExactly(
                new DraftCompleteness.Item("SAL-HOUSE-RENT-ALLOWANCE", "House rent allowance", DraftCompleteness.Direction.REDUCES, Money.ZERO,
                        Money.of("400000"), Optional.of(Money.of("500000")), Optional.of("ANY_OTHER_PLACE"),
                        Money.of("119600")),
                new DraftCompleteness.Item("DED-SCHEDULE-XV", "Savings and payments under Schedule XV", DraftCompleteness.Direction.REDUCES, Money.ZERO,
                        Money.of("150000"), Optional.empty(), Optional.empty(), Money.of("46800")),
                new DraftCompleteness.Item("DED-NPS-OWN", "Your own pension contribution", DraftCompleteness.Direction.REDUCES, Money.ZERO,
                        Money.of("50000"), Optional.empty(), Optional.empty(), Money.of("15600")),
                new DraftCompleteness.Item("DED-HEALTH-FAMILY", "Health insurance and care for you and your family", DraftCompleteness.Direction.REDUCES, Money.ZERO,
                        Money.of("25000"), Optional.empty(), Optional.empty(), Money.of("7800")));
    }

    @Test
    void items_whenTheRegimeAllowsNoneOfThem_isEmpty() {
        // Given the new regime: no Schedule XV, s.124(3), health or HRA (s.202(2)(a)), so every worth is nil and dropped
        EngineInputs inputs = inputs("NEW_TAX_REGIME");

        // When / Then
        assertThat(SERVICE.items(inputs)).isEmpty();
    }

    @Test
    void omittedIncome_whenConfirmedAisHoldsUnenteredDividendAndSavingsInterest_pricesEachBySecondRun() {
        // Given — old regime at 31.2% marginal rate (30% + 4% cess); unmapped SFT purchase is ignored
        EngineInputs inputs = inputs("FIRST_SCHEDULE_RATES");
        List<DepartmentFigures.Item> ais = List.of(
                aisItem("partB1", "Dividend", "TDS-393(1)[Table: S.No. 7]", "10000"),
                aisItem("partB2", "Interest from savings bank", "SFT-SAVINGS", "20000"),
                aisItem("partB2", "Purchase of securities and units of mutual funds", "SFT-2518(Pur)", "50000"));

        // When
        List<DraftCompleteness.Item> omitted = SERVICE.omittedIncome(inputs, ais);

        // Then — dividend 10,000 → 3,120; savings interest 20,000 less 10,000 s.153 → 10,000 taxable → 3,120
        assertThat(omitted).containsExactly(
                new DraftCompleteness.Item("OS-DIVIDEND", "Dividends", DraftCompleteness.Direction.RAISES, Money.ZERO, Money.of("10000"),
                        Optional.empty(), Optional.empty(), Money.of("3120")),
                new DraftCompleteness.Item("OS-INTEREST", "Interest income", DraftCompleteness.Direction.RAISES, Money.ZERO, Money.of("20000"),
                        Optional.empty(), Optional.empty(), Money.of("3120")));
    }

    @Test
    void omittedIncome_whenPartiallyEnteredOrCoveredBySection153_subtractsEnteredAndDropsZeroWorth() {
        // Given — 4,000 dividend already entered; AIS has 10,000 dividend (omitted 6,000 → 1,872) and 8,000 savings (s.153 → 0)
        EngineInputs base = inputs("FIRST_SCHEDULE_RATES");
        OtherSourceItem enteredDividend = new OtherSourceItem(OtherSourceKind.DIVIDEND, Money.of("4000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.empty(), Money.ZERO);
        EngineInputs withDividend = new EngineInputs(base.taxYear(), base.regime(), base.temporal(),
                base.entered().withOtherSourceItems(List.of(enteredDividend)), base.assessee(), base.family(),
                base.ledgers(), base.elections(), base.capitalGains(), base.filing());
        List<DepartmentFigures.Item> ais = List.of(
                aisItem("partB1", "Dividend", "TDS-393(1)[Table: S.No. 7]", "10000"),
                aisItem("partB2", "Interest from savings bank", "SFT-SAVINGS", "8000"));

        // When
        List<DraftCompleteness.Item> omitted = SERVICE.omittedIncome(withDividend, ais);

        // Then
        assertThat(omitted).containsExactly(
                new DraftCompleteness.Item("OS-DIVIDEND", "Dividends", DraftCompleteness.Direction.RAISES, Money.of("4000"), Money.of("6000"),
                        Optional.empty(), Optional.empty(), Money.of("1872")));
    }

    @Test
    void omittedIncome_whenTheEnteredDividendAndItsTaxMakeTheReportedAmount_findsNothingOmitted() {
        // Given — the payer reports 10,000; 9,000 reached the person after 1,000 of tax (W-089d)
        EngineInputs base = inputs("FIRST_SCHEDULE_RATES");
        OtherSourceItem dividend = new OtherSourceItem(OtherSourceKind.DIVIDEND, Money.of("9000"), Money.ZERO, Money.ZERO,
                Money.ZERO, false, Optional.empty(), Money.of("1000"));
        EngineInputs withDividend = new EngineInputs(base.taxYear(), base.regime(), base.temporal(),
                base.entered().withOtherSourceItems(List.of(dividend)), base.assessee(), base.family(),
                base.ledgers(), base.elections(), base.capitalGains(), base.filing());

        // When / Then
        assertThat(SERVICE.omittedIncome(withDividend, List.of(
                aisItem("partB1", "Dividend", "TDS-393(1)[Table: S.No. 7]", "10000")))).isEmpty();
    }

    private static DepartmentFigures.Item aisItem(String part, String category, String code, String amount) {
        return new DepartmentFigures.Item(part, Optional.of(category), Optional.of(code), Optional.of(category),
                Optional.of("SOURCE"), Optional.of("1"), Optional.of(Money.of(amount)), 0);
    }
}
