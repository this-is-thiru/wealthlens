package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.pipeline.ComponentSet;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeValue;
import com.thiru.wealthlens.tax.engine.pipeline.SalaryBases;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.cap.CapResult;
import com.thiru.wealthlens.tax.engine.rules.cap.Headroom;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.ExplanationTerms;
import com.thiru.wealthlens.tax.engine.rules.pack.Explanations;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.Sentences;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Trace lines in plain language (W-116, D-671), on the shipped TY 2026-27 content: each expected sentence is the
 * template in {@code content/explanations.json} with the figures written in by hand, and the other limits in name order.
 */
class ExplanationRendererTest {

    private static final TaxYearId TY_2026_27 = TaxYearId.of(2026);

    private static final RulePack PACK = ShippedRulePacks.compile("rulepacks", Set.of(TY_2026_27)).load(TY_2026_27);

    private static final RuleId HRA = new RuleId("SAL-HOUSE-RENT-ALLOWANCE");

    private static final RuleId RENT_PAID = new RuleId("DED-RENT-PAID");

    private static final RegimeCode NEW_TAX_REGIME = new RegimeCode("NEW_TAX_REGIME");

    private static TraceLine line(RuleId rule, NodeValue in, NodeValue out) {
        return TraceLine.of(1, new NodeId("salary.exemptions"), rule, StepKind.EXEMPTION, in, out,
                PACK.rule(rule).headProvenance());
    }

    private static TraceLine hra() {
        return line(HRA, MoneyValue.of(Money.of("240000")), MoneyValue.of(Money.of("120000")));
    }

    @Test
    void explain_whenRentBindsHra_saysWhatItIsWhyAndThatTheOtherLimitsWouldNotHelp() {
        // Given
        TraceLine bound = hra().withLimitedBy("rent less one-tenth of salary");

        // When / Then
        assertThat(ExplanationRenderer.explain(bound, PACK.explanations())).isEqualTo(
                "Of the ₹2,40,000 house rent allowance you received for this home, ₹1,20,000 is not taxed. It is limited by"
                        + " how far your rent exceeds a share of your salary; paying more rent, with evidence, would raise"
                        + " it, up to the next limit. Raising any of the other limits alone would not change it: allowance"
                        + " received, percentage of salary.");
    }

    @Test
    void explain_whenTheLocationBindsHra_namesThatLimitAndTheOthers() {
        // Given
        TraceLine bound = hra().withLimitedBy("percentage of salary");

        // When / Then
        assertThat(ExplanationRenderer.explain(bound, PACK.explanations())).isEqualTo(
                "Of the ₹2,40,000 house rent allowance you received for this home, ₹1,20,000 is not taxed. It is limited by"
                        + " the share of your salary the home's location allows; paying more rent would not raise it."
                        + " Raising any of the other limits alone would not change it: allowance received, rent less"
                        + " one-tenth of salary.");
    }

    @Test
    void explain_whenANodeAddsAClauseAfterTheLimit_stillFindsTheLimit() {
        // Given s.134's line, which names the total income after the limit (RentPaidDeduction)
        TraceLine bound = line(RENT_PAID, MoneyValue.of(Money.of("10000000")), MoneyValue.of(Money.of("60000")))
                .withLimitedBy("25% of total income, on total income before this deduction 240000.00");

        // When / Then
        assertThat(ExplanationRenderer.explain(bound, PACK.explanations())).isEqualTo(
                "Of the ₹1,00,00,000 rent you paid, ₹60,000 is deducted. It is limited by a share of your total income;"
                        + " paying more rent would not raise it. Raising any of the other limits alone would not change it:"
                        + " 5000 per month, rent less 10% of total income.");
    }

    @Test
    void explain_whenTheLineNamesNoLimit_saysOnlyWhatItIs() {
        // Given / When / Then
        assertThat(ExplanationRenderer.explain(hra(), PACK.explanations()))
                .isEqualTo("Of the ₹2,40,000 house rent allowance you received for this home, ₹1,20,000 is not taxed.");
    }

    @Test
    void explain_whenWhatBoundIsNotALimit_showsItAsTheLineStatesIt() {
        // Given a home not rented, which no limit of the least-of names
        TraceLine owned = line(HRA, MoneyValue.of(Money.of("240000")), MoneyValue.of(Money.ZERO))
                .withLimitedBy("not rented: the home is owned or no rent was paid");

        // When / Then
        assertThat(ExplanationRenderer.explain(owned, PACK.explanations())).isEqualTo(
                "Of the ₹2,40,000 house rent allowance you received for this home, ₹0 is not taxed. not rented: the home is"
                        + " owned or no rent was paid");
    }

    @Test
    void explain_whenTheRuleHasNoExplanation_showsTheRuleId() {
        // Given
        TraceLine unexplained = line(new RuleId("DED-SCHEDULE-XV"), MoneyValue.of(Money.ZERO), MoneyValue.of(Money.ZERO));

        // When / Then
        assertThat(ExplanationRenderer.explain(unexplained, Explanations.none())).isEqualTo("DED-SCHEDULE-XV");
    }

    @Test
    void explain_whenAFigureTheTemplateNamesIsNotMoney_showsTheRuleIdRatherThanAPlaceholder() {
        // Given
        TraceLine notMoney = line(HRA, new ComponentSet(Map.of()), MoneyValue.of(Money.of("120000")));

        // When / Then
        assertThat(ExplanationRenderer.explain(notMoney, PACK.explanations())).isEqualTo("SAL-HOUSE-RENT-ALLOWANCE");
    }

    @Test
    void explain_whenAPerquisiteNamesNoLimit_valuesItAndShowsTheEnginesReason() {
        // Given — club expenditure, its limitedBy the engine's own text until W-327
        TraceLine club = line(new RuleId("PERQ-CLUB"), MoneyValue.of(Money.of("50000")), MoneyValue.of(Money.of("50000")))
                .withLimitedBy("CLUB, less the recovery 0.00");

        // When / Then
        assertThat(ExplanationRenderer.explain(club, PACK.explanations()))
                .isEqualTo("Club expenditure your employer paid is valued at ₹50,000 as a perquisite. CLUB, less the recovery 0.00");
    }

    @Test
    void explain_whenARowIsAnExclusion_saysItIsNotTaxedWithoutAFigure() {
        // Given
        TraceLine telephone = line(new RuleId("PERQ-TELEPHONE"), MoneyValue.of(Money.of("12000")), MoneyValue.of(Money.ZERO));

        // When / Then
        assertThat(ExplanationRenderer.explain(telephone, PACK.explanations()))
                .isEqualTo("Telephone and mobile phone expenses your employer pays are not taxed as a perquisite.");
    }

    @Test
    void explain_whenTheFigureIsNotMoneyAndTheSentenceNamesNone_rendersTheSentence() {
        // Given — a salary base, whose out is the bases by employment (W-325 C3a)
        TraceLine base = line(new RuleId("SAL-SALARY-FOR-HRA"), new ComponentSet(Map.of()), new SalaryBases(Map.of()));

        // When / Then
        assertThat(ExplanationRenderer.explain(base, PACK.explanations())).isEqualTo(
                "This is the salary your house rent allowance is measured against: the pay lines the law counts for it.");
    }

    @Test
    void explain_whenADeductionIsBarredByTheRegime_saysNothingIsDeductedAndWhy() {
        // Given
        TraceLine barred = line(new RuleId("DED-EDUCATION-LOAN"), MoneyValue.of(Money.of("40000")), MoneyValue.of(Money.ZERO))
                .withLimitedBy("disallowed in the NEW_TAX_REGIME regime");

        // When / Then
        assertThat(ExplanationRenderer.explain(barred, PACK.explanations())).isEqualTo(
                "₹0 of the interest on your loan for higher education is deducted. disallowed in the NEW_TAX_REGIME regime");
    }

    @Test
    void explain_whenTheDeductionsReachGrossTotalIncome_namesBothFigures() {
        // Given — ChapterEightNode:238: in is the deductions' total, out the gross total income that limits them
        TraceLine capped = line(new RuleId("DED-WITHIN-GROSS-TOTAL"), MoneyValue.of(Money.of("250000")),
                MoneyValue.of(Money.of("180000")));

        // When / Then
        assertThat(ExplanationRenderer.explain(capped, PACK.explanations()))
                .isEqualTo("Your deductions of ₹2,50,000 together are limited to your gross total income of ₹1,80,000.");
    }

    @Test
    void explain_whenTheCapsInputIsNotMoney_showsTheRuleId() {
        // Given — the sentence names {in}, which this line does not hold in money
        TraceLine notMoney = line(new RuleId("DED-WITHIN-GROSS-TOTAL"), new ComponentSet(Map.of()),
                MoneyValue.of(Money.of("180000")));

        // When / Then
        assertThat(ExplanationRenderer.explain(notMoney, PACK.explanations())).isEqualTo("DED-WITHIN-GROSS-TOTAL");
    }

    @Test
    void explain_whenALineMeasuresAnIntermediateFigure_describesItWithoutAFigure() {
        // Given — a MEASURE line (W-325b C1a)
        TraceLine measure = line(new RuleId("HP-UNREALISED-RENT"), MoneyValue.of(Money.of("300000")),
                MoneyValue.of(Money.of("240000")));

        // When / Then
        assertThat(ExplanationRenderer.explain(measure, PACK.explanations()))
                .isEqualTo("Rent you could not realise is left out before this house's annual value is found.");
    }

    @Test
    void explain_whenCessIsCharged_namesTheTaxItIsOnAndTheCess() {
        // Given — CessNode:63: in is tax with surcharge, out the cess
        TraceLine cess = line(new RuleId("RATE-HEALTH-EDUCATION-CESS"), MoneyValue.of(Money.of("102500")),
                MoneyValue.of(Money.of("4100")));

        // When / Then
        assertThat(ExplanationRenderer.explain(cess, PACK.explanations()))
                .isEqualTo("On tax and surcharge of ₹1,02,500, the health and education cess is ₹4,100.");
    }

    @Test
    void explain_whenASlabLinesFigureIsTaxByBasis_rendersTheSentenceThatNamesNoFigure() {
        // Given — TaxByBasisNode:97: out is the tax by basis, not money (W-325c C1a)
        TraceLine slab = line(new RuleId("RATE-SLAB-NEW-TAX-REGIME"), MoneyValue.of(Money.of("1200000")),
                TaxByBasis.atSlabRatesOnly(Money.of("60000")));

        // When / Then
        assertThat(ExplanationRenderer.explain(slab, PACK.explanations()))
                .isEqualTo("This is the tax on your income at the default regime's slab rates.");
    }

    @Test
    void explain_whenTheReturnIsLate_saysWhatTheInterestIsForAndKeepsThePeriod() {
        // Given — InterestAndFeeNode:211; the reason carries the period (W-325c C2a)
        TraceLine late = line(new RuleId("INT-LATE-RETURN"), MoneyValue.of(Money.of("87700")), MoneyValue.of(Money.of("877")))
                .withLimitedBy("one month from 2027-08-01");

        // When / Then
        assertThat(ExplanationRenderer.explain(late, PACK.explanations())).isEqualTo(
                "Interest of ₹877 is charged because the return was furnished after its due date. one month from 2027-08-01");
    }

    @Test
    void explain_whenAChargeIsNotDeducted_namesTheChargeAndTheNilDeducted() {
        // Given — CapitalGainsCharges:49: in is the charge, out nil under the NOT_DEDUCTED limb (W-325d C2a)
        TraceLine stt = line(new RuleId("CG-CHARGE-STT"), MoneyValue.of(Money.of("500")), MoneyValue.of(Money.ZERO))
                .withLimitedBy("STT on the TRANSFER: NOT_DEDUCTED");

        // When / Then
        assertThat(ExplanationRenderer.explain(stt, PACK.explanations())).isEqualTo(
                "Of the ₹500 of securities transaction tax, ₹0 is deducted in working out the gain. STT on the TRANSFER:"
                        + " NOT_DEDUCTED");
    }

    @Test
    void explain_whenACostIsIndexed_namesTheGainBeforeAndAfter() {
        // Given — CapitalGainsIndexation:78: in is the gain, out the gain with the cost indexed
        TraceLine indexed = line(new RuleId("CG-INDEXED-COST-LAND-BUILDING"), MoneyValue.of(Money.of("1000000")),
                MoneyValue.of(Money.of("600000")));

        // When / Then
        assertThat(ExplanationRenderer.explain(indexed, PACK.explanations()))
                .isEqualTo("With its cost indexed for inflation, the ₹10,00,000 gain is ₹6,00,000.");
    }

    @Test
    void explain_whenSetOffWithinCapitalGainsIsOnAnIncomeLine_describesItWithoutAFigure() {
        // Given — CapitalGainsNode:142: one rule on INCOME, MEASURE and SET_OFF lines, one sentence for all (W-325c C1a)
        RuleId setOff = new RuleId("SETOFF-WITHIN-CAPITAL-GAINS");
        TraceLine income = TraceLine.of(1, new NodeId("capitalgains.income"), setOff, StepKind.INCOME,
                MoneyValue.of(Money.of("150000")), MoneyValue.of(Money.of("150000")), PACK.rule(setOff).headProvenance())
                .withLimitedBy("LONG_TERM_LISTED_EQUITY");

        // When / Then
        assertThat(ExplanationRenderer.explain(income, PACK.explanations())).isEqualTo(
                "This line totals your capital gains and losses of each kind and sets a loss against gains in the order"
                        + " shown. LONG_TERM_LISTED_EQUITY");
    }

    @Test
    void explain_whenARegimeDisallowsTheRule_saysSoInWordsAndLeavesTheProvisionToLimitedBy() {
        // Given — LoanInterestDeduction under the default regime: whyNot is the audit text, the reason its facts
        TraceLine barred = line(new RuleId("DED-EDUCATION-LOAN"), MoneyValue.of(Money.of("40000")), MoneyValue.of(Money.ZERO))
                .withLimitedBy("disallowed in the NEW_TAX_REGIME regime: Income-tax Act, 2025 s.202(2)(a) computes the new"
                        + " tax regime's total income without this deduction (REG-NEW-TAX-REGIME-NO-EXEMPTION)")
                .withReason(new Reason(ReasonCodes.REGIME_DISALLOWS, Map.of("regime", new ReasonFact.RegimeFact(NEW_TAX_REGIME))));

        // When / Then
        assertThat(ExplanationRenderer.explain(barred, PACK.explanations())).isEqualTo(
                "₹0 of the interest on your loan for higher education is deducted. It is not allowed under the default regime.");
    }

    @Test
    void explain_whenTheRowIsWrittenForAnotherRegime_saysTheRuleDoesNotApplyThere() {
        // Given
        TraceLine excluded = hra().withLimitedBy("not in the NEW_TAX_REGIME regime")
                .withReason(new Reason(ReasonCodes.REGIME_EXCLUDES_ROW, Map.of("regime", new ReasonFact.RegimeFact(NEW_TAX_REGIME))));

        // When / Then
        assertThat(ExplanationRenderer.explain(excluded, PACK.explanations())).isEqualTo(
                "Of the ₹2,40,000 house rent allowance you received for this home, ₹1,20,000 is not taxed. This rule does"
                        + " not apply under the default regime.");
    }

    @Test
    void explain_whenTheReasonsRegimeHasNoWord_showsLimitedByRatherThanAPlaceholder() {
        // Given — the year's content with no regime terms
        Explanations noTerms = new Explanations(PACK.explanations().otherLimits(), PACK.explanations().byRule(),
                PACK.explanations().reasons(), new ExplanationTerms(Map.of(), PACK.explanations().headTerms(),
                PACK.explanations().partTerms(), PACK.explanations().sttStateTerms()), PACK.explanations().headroom(), Sentences.NONE);
        TraceLine barred = hra().withLimitedBy("disallowed in the NEW_TAX_REGIME regime")
                .withReason(new Reason(ReasonCodes.REGIME_DISALLOWS, Map.of("regime", new ReasonFact.RegimeFact(NEW_TAX_REGIME))));

        // When / Then
        assertThat(ExplanationRenderer.explain(barred, noTerms)).isEqualTo(
                "Of the ₹2,40,000 house rent allowance you received for this home, ₹1,20,000 is not taxed. disallowed in the"
                        + " NEW_TAX_REGIME regime");
    }

    @Test
    void explain_whenACapCountsOnlyThePartAboveAThreshold_namesTheThresholdInWords() {
        // Given — EmployerContributionNode:111: 8,00,000 contributed, 7,50,000 the year's threshold
        TraceLine excess = line(new RuleId("PERQ-EMPLOYER-CONTRIBUTION"), MoneyValue.of(Money.of("800000")),
                MoneyValue.of(Money.of("50000"))).withCapResult(new CapResult(Money.of("50000"),
                        "CONTRIBUTIONS in excess of fixed", Optional.of(new Reason(ReasonCodes.CAP_IN_EXCESS,
                                Map.of("threshold", new ReasonFact.MoneyFact(Money.of("750000")))))));

        // When / Then
        assertThat(ExplanationRenderer.explain(excess, PACK.explanations())).isEqualTo(
                "₹50,000 of your employer's contributions to your provident, pension and superannuation funds is taxed as"
                        + " a perquisite. Only the part above ₹7,50,000 counts.");
    }

    @Test
    void explain_whenTheAggregateCeilingBinds_namesTheCeiling() {
        // Given — ScheduleXvDeduction:119 with the ceiling bound
        TraceLine ceiling = line(new RuleId("DED-SCHEDULE-XV"), MoneyValue.of(Money.of("180000")),
                MoneyValue.of(Money.of("150000"))).withCapResult(new CapResult(Money.of("150000"), "aggregate ceiling",
                        Optional.of(new Reason(ReasonCodes.CAP_AGGREGATE_CEILING,
                                Map.of("ceiling", new ReasonFact.MoneyFact(Money.of("150000")))))));

        // When / Then
        assertThat(ExplanationRenderer.explain(ceiling, PACK.explanations())).isEqualTo(
                "₹1,50,000 is deducted for your savings and payments under Schedule XV. It is limited by the overall"
                        + " ceiling of ₹1,50,000 on these amounts together.");
    }

    @Test
    void explain_whenACapIsAShare_namesTheShareAsAPercentage() {
        // Given — RetirementNode:225: a government gratuity, 100% of the payment received
        TraceLine share = line(new RuleId("RET-GRATUITY-GOVERNMENT"), MoneyValue.of(Money.of("900000")),
                MoneyValue.of(Money.of("900000"))).withCapResult(new CapResult(Money.of("900000"),
                        "100% of PAYMENT_RECEIVED", Optional.of(new Reason(ReasonCodes.CAP_SHARE,
                                Map.of("share", new ReasonFact.ShareFact(Rate.percent("100")))))));

        // When / Then
        assertThat(ExplanationRenderer.explain(share, PACK.explanations())).isEqualTo(
                "Of the ₹9,00,000 government gratuity you received, ₹9,00,000 is not taxed. It is 100% of the amount it"
                        + " applies to.");
    }

    @Test
    void explain_whenAReasonCarriesCounts_writesThemAsNumbers() {
        // Given — LeaveTravelExemption:92: a journey beyond the block's two
        TraceLine journey = line(new RuleId("SAL-LEAVE-TRAVEL-CONCESSION"), MoneyValue.of(Money.of("40000")),
                MoneyValue.of(Money.ZERO)).withLimitedBy("journeys in block: the Rules exempt 2 in each block of 4 calendar years")
                .withReason(new Reason(ReasonCodes.LTC_JOURNEYS_IN_BLOCK, Map.of("journeys", new ReasonFact.CountFact(2),
                        "years", new ReasonFact.CountFact(4))));

        // When / Then
        assertThat(ExplanationRenderer.explain(journey, PACK.explanations())).isEqualTo(
                "₹0 of your leave travel concession is not taxed. Nothing is exempt for this journey: the rules exempt only"
                        + " 2 journeys in each block of 4 calendar years.");
    }

    @Test
    void explain_whenAReasonCarriesATaxYear_writesItsLabel() {
        // Given — RetirementNode:160: a deduction under the entry allowed in TY 2021-22
        TraceLine barred = line(new RuleId("RET-VOLUNTARY-RETIREMENT"), MoneyValue.of(Money.of("500000")),
                MoneyValue.of(Money.ZERO)).withLimitedBy("barred by RET-BAR-ONCE-ONLY; a deduction under this entry was allowed"
                        + " in 2021-22").withReason(new Reason(ReasonCodes.RETIREMENT_ALLOWED_BEFORE,
                                Map.of("year", new ReasonFact.TaxYearFact(TaxYearId.of(2021)))));

        // When / Then
        assertThat(ExplanationRenderer.explain(barred, PACK.explanations())).isEqualTo(
                "₹0 of your voluntary retirement compensation is not taxed. Nothing is deducted: a deduction under this"
                        + " entry was already allowed in 2021-22.");
    }

    @Test
    void explain_whenAReasonCarriesTwoFigures_writesBothInIndianNotation() {
        // Given — NotifiedRetirementLimits:121: 20,00,000 less 5,00,000 earlier and 4,00,000 this year = 11,00,000
        TraceLine aggregate = line(new RuleId("RET-GRATUITY-AGGREGATE"), MoneyValue.of(Money.of("1500000")),
                MoneyValue.of(Money.of("1100000"))).withLimitedBy("notified limit less the 500000.00 allowed in earlier years")
                .withReason(new Reason(ReasonCodes.RETIREMENT_CEILING_USED_THIS_YEAR, Map.of(
                        "before", new ReasonFact.MoneyFact(Money.of("500000")),
                        "thisYear", new ReasonFact.MoneyFact(Money.of("400000")))));

        // When / Then
        assertThat(ExplanationRenderer.explain(aggregate, PACK.explanations())).isEqualTo(
                "Of the ₹15,00,000 gratuity you received, ₹11,00,000 is not taxed within the ceiling across all your employers"
                        + " and years. The ceiling across all your employers and years is reduced by the ₹5,00,000 allowed in"
                        + " earlier years and the ₹4,00,000 allowed on this year's earlier payments.");
    }

    @Test
    void explain_whenALoanIsValuedAtTheBankRate_writesTheRateAndTheFigures() {
        // Given — LoanPerquisite:74: 9% a year on the balances, 45,000, less 10,000 paid = 35,000
        TraceLine loan = line(new RuleId("PERQ-LOAN"), MoneyValue.of(Money.of("500000")), MoneyValue.of(Money.of("35000")))
                .withLimitedBy("interest at 9% a year on 12 month-end balances totalling 6000000.00, 45000.00, less 10000.00 paid")
                .withReason(new Reason(ReasonCodes.LOAN_INTEREST_AT_BANK_RATE, Map.of(
                        "rate", new ReasonFact.ShareFact(Rate.percent("9")),
                        "interest", new ReasonFact.MoneyFact(Money.of("45000")),
                        "paid", new ReasonFact.MoneyFact(Money.of("10000")))));

        // When / Then
        assertThat(ExplanationRenderer.explain(loan, PACK.explanations())).isEqualTo(
                "An interest-free or cheaper loan from your employer is valued at ₹35,000 as a perquisite. Interest at 9%"
                        + " a year on the month-end balances comes to ₹45,000, less the ₹10,000 you paid.");
    }

    @Test
    void explain_whenSecuritiesAreValued_writesTheUnitsAndBothFigures() {
        // Given — SpecifiedSecurityPerquisite:61: 2,000 units, 5,00,000 in all, 20,000 paid
        TraceLine security = line(new RuleId("PERQ-SPECIFIED-SECURITY"), MoneyValue.of(Money.of("500000")),
                MoneyValue.of(Money.of("480000"))).withLimitedBy("2000 at a fair market value of 500000.00 in all")
                .withReason(new Reason(ReasonCodes.SECURITY_VALUE, Map.of("units", new ReasonFact.CountFact(2000),
                        "value", new ReasonFact.MoneyFact(Money.of("500000")),
                        "paid", new ReasonFact.MoneyFact(Money.of("20000")))));

        // When / Then
        assertThat(ExplanationRenderer.explain(security, PACK.explanations())).isEqualTo(
                "Shares or securities your employer allotted or transferred to you free or cheaper is valued at ₹4,80,000 as"
                        + " a perquisite. 2000 units at a fair market value of ₹5,00,000 in all, less the ₹20,000 you paid.");
    }

    @Test
    void explain_whenAnEducationLoanIsPastItsYears_writesTheInitialYearAndTheCount() {
        // Given — LoanInterestDeduction:76: initial tax year 2018-19 and the seven after it
        TraceLine loan = line(new RuleId("DED-EDUCATION-LOAN"), MoneyValue.of(Money.of("80000")), MoneyValue.of(Money.ZERO))
                .withLimitedBy("outside the initial tax year 2018-19 and the 7 after it")
                .withReason(new Reason(ReasonCodes.EDUCATION_LOAN_OUTSIDE_YEARS, Map.of(
                        "initial", new ReasonFact.TaxYearFact(TaxYearId.of(2018)), "years", new ReasonFact.CountFact(7))));

        // When / Then
        assertThat(ExplanationRenderer.explain(loan, PACK.explanations())).isEqualTo(
                "₹0 of the interest on your loan for higher education is deducted. Nothing is deducted: interest counts only"
                        + " for the initial tax year 2018-19 and the 7 years after it.");
    }

    @Test
    void explain_whenCheckUpsAreSplit_writesBothShares() {
        // Given — HealthInsuranceDeduction:293: 5,000 split 2,857.14 and 2,142.86
        TraceLine split = line(new RuleId("DED-HEALTH-CHECKUP"), MoneyValue.of(Money.of("5000")),
                MoneyValue.of(Money.of("5000"))).withLimitedBy("split in the ratio claimed: 2857.14 family, 2142.86 parents")
                .withReason(new Reason(ReasonCodes.HEALTH_CHECKUP_SPLIT, Map.of(
                        "family", new ReasonFact.MoneyFact(Money.of("2857.14")),
                        "parents", new ReasonFact.MoneyFact(Money.of("2142.86")))));

        // When / Then
        assertThat(ExplanationRenderer.explain(split, PACK.explanations())).isEqualTo(
                "This line splits your preventive health check-ups between your own family's limit and your parents', as you"
                        + " claimed them. It is split as you claimed: ₹2,857.14 for your family and ₹2,142.86 for your parents.");
    }

    @Test
    void explain_whenASchemeSumForSeveralYearsCountsWhole_saysNotToEnterItAgain() {
        // Given
        TraceLine whole = line(new RuleId("DED-HEALTH-SPREAD"), MoneyValue.of(Money.of("20000")),
                MoneyValue.of(Money.of("20000"))).withLimitedBy("paid for 2 tax years and counted whole")
                .withReason(new Reason(ReasonCodes.HEALTH_COUNTED_WHOLE, Map.of()));

        // When / Then
        assertThat(ExplanationRenderer.explain(whole, PACK.explanations())).isEqualTo(
                "You paid ₹20,000 at once for several years of health cover or care. It is counted whole in the year you"
                        + " paid it, because only an insurance premium is spread over its years. Do not enter it again in a"
                        + " later year.");
    }

    @Test
    void explain_whenABusinessTrustIsCharged_writesItsThreeFigures() {
        // Given — OtherSourcesNode:258: 1,50,000 distributed, 1,00,000 issue price, 20,000 earlier = 30,000
        TraceLine trust = line(new RuleId("OS-BUSINESS-TRUST"), MoneyValue.of(Money.of("150000")),
                MoneyValue.of(Money.of("30000"))).withLimitedBy("business trust holding 0: 150000.00 distributed less …")
                .withReason(new Reason(ReasonCodes.BUSINESS_TRUST_SPECIFIED_SUM, Map.of(
                        "distributed", new ReasonFact.MoneyFact(Money.of("150000")),
                        "issued", new ReasonFact.MoneyFact(Money.of("100000")),
                        "earlier", new ReasonFact.MoneyFact(Money.of("20000")))));

        // When
        String explained = ExplanationRenderer.explain(trust, PACK.explanations());

        // Then — the row's own sentence, then the reason with all three figures
        assertThat(explained).endsWith("It is the ₹1,50,000 distributed, less the ₹1,00,000 issue price and the ₹20,000"
                + " charged in earlier years, never below nil.");
    }

    @Test
    void explain_whenALossIsSetAgainstAnotherHead_namesBothHeadsInWords() {
        // Given — SetOffNode:270: a house-property loss against salary
        TraceLine setOff = line(new RuleId("SETOFF-HOUSE-PROPERTY"), MoneyValue.of(Money.of("1000000")),
                MoneyValue.of(Money.of("150000"))).withLimitedBy("HOUSE_PROPERTY loss against SALARIES; order […]")
                .withReason(new Reason(ReasonCodes.LOSS_SET_OFF_AGAINST_HEAD, Map.of(
                        "loss", new ReasonFact.HeadFact(HeadCode.HOUSE_PROPERTY),
                        "against", new ReasonFact.HeadFact(HeadCode.SALARIES))));

        // When / Then
        assertThat(ExplanationRenderer.explain(setOff, PACK.explanations()))
                .endsWith("Your loss from house property is set against your income from salary.");
    }

    @Test
    void explain_whenACarriedLossMeetsACapitalGainsPart_namesTheYearAndThePart() {
        // Given — CarriedLossSetOff:199: the 2023-24 loss against short-term gains on listed shares
        TraceLine carried = line(new RuleId("SETOFF-CARRIED-CAPITAL-GAINS"), MoneyValue.of(Money.of("50000")),
                MoneyValue.of(Money.of("50000"))).withLimitedBy("short-term loss of 2023-24 against SHORT_TERM_LISTED_EQUITY")
                .withReason(new Reason(ReasonCodes.CARRIED_LOSS_AGAINST_PART, Map.of(
                        "year", new ReasonFact.TaxYearFact(TaxYearId.of(2023)),
                        "part", new ReasonFact.PartFact(new CapitalGainsPart("SHORT_TERM_LISTED_EQUITY")))));

        // When / Then
        assertThat(ExplanationRenderer.explain(carried, PACK.explanations()))
                .endsWith("The loss of 2023-24 is set against your short-term gains on listed shares and equity funds.");
    }

    @Test
    void explain_whenATermIsDecided_writesBothDatesInWordsAndTheMonths() {
        // Given — CapitalGainsTerm:69: a listed share held 1 April 2024 to 2 June 2025 under a twelve-month period
        TraceLine held = line(new RuleId("CG-TERM-LISTED-SECURITY"), MoneyValue.of(Money.of("10000")),
                MoneyValue.of(Money.of("10000"))).withLimitedBy("Held 2024-04-01 → 2025-06-02: more than 12 months")
                .withReason(new Reason(ReasonCodes.CG_HELD_LONG_TERM, Map.of(
                        "bought", new ReasonFact.DateFact(LocalDate.of(2024, 4, 1)),
                        "sold", new ReasonFact.DateFact(LocalDate.of(2025, 6, 2)),
                        "months", new ReasonFact.CountFact(12))));

        // When / Then
        assertThat(ExplanationRenderer.explain(held, PACK.explanations()))
                .endsWith("Held from 1 April 2024 to 2 June 2025, more than 12 months, so it is long-term.");
    }

    @Test
    void explain_whenASalesSttIsDerived_namesTheStateInWords() {
        // Given — CapitalGainsStt:82: no record of the sale's STT; the row says chargeable
        TraceLine derived = line(new RuleId("STT-SALE-DELIVERY"), MoneyValue.of(Money.of("10000")),
                MoneyValue.of(Money.of("10000"))).withLimitedBy("STT on the sale: CHARGEABLE (NSE, DELIVERY)")
                .withReason(new Reason(ReasonCodes.CG_STT_ON_SALE, Map.of("state",
                        new ReasonFact.SttStateFact("CHARGEABLE"))));

        // When / Then
        assertThat(ExplanationRenderer.explain(derived, PACK.explanations())).endsWith("No record shows the STT on the"
                + " sale; under the year's rule it was chargeable to securities transaction tax.");
    }

    @Test
    void explain_whenADefermentDateIsRelieved_writesTheDatesAndTheTaxLeftOut() {
        // Given — InterestAndFeeNode:212: paid enough by 15 June 2026, and 87,750 left out, paid by 31 March 2027
        TraceLine relieved = line(new RuleId("INT-DEFERMENT"), MoneyValue.of(Money.ZERO), MoneyValue.of(Money.ZERO))
                .withLimitedBy("by 2026-06-15, paid enough; relieved 87750.00: …")
                .withReason(new Reason(ReasonCodes.DEFERMENT_PAID_ENOUGH_RELIEVED, Map.of(
                        "date", new ReasonFact.DateFact(LocalDate.of(2026, 6, 15)),
                        "relieved", new ReasonFact.MoneyFact(Money.of("87750")),
                        "paidBy", new ReasonFact.DateFact(LocalDate.of(2027, 3, 31)))));

        // When / Then
        assertThat(ExplanationRenderer.explain(relieved, PACK.explanations())).endsWith("By 15 June 2026 you had paid"
                + " enough. The ₹87,750 of tax on income that arose after that date is left out, as it was paid by"
                + " 31 March 2027.");
    }

    @Test
    void explain_whenTheUnusedExemptionIsTakenFromAPart_writesBothFiguresAndThePart() {
        // Given — TaxByBasisNode:205: 1,00,000 of the basic exemption unused, 50,000 of it taken from long-term other
        TraceLine shifted = line(new RuleId("RATE-CG-SHORTFALL-ORDER"), MoneyValue.of(Money.of("80000")),
                MoneyValue.of(Money.of("30000"))).withLimitedBy("LONG_TERM_OTHER less 50000.00: …")
                .withReason(new Reason(ReasonCodes.CG_SHORTFALL_TAKEN_FROM_PART, Map.of(
                        "part", new ReasonFact.PartFact(new CapitalGainsPart("LONG_TERM_OTHER")),
                        "taken", new ReasonFact.MoneyFact(Money.of("50000")),
                        "shortfall", new ReasonFact.MoneyFact(Money.of("100000")))));

        // When / Then
        assertThat(ExplanationRenderer.explain(shifted, PACK.explanations())).endsWith("Your other income leaves"
                + " ₹1,00,000 of the basic exemption unused, so ₹50,000 of your other long-term gains is not taxed.");
    }

    @Test
    void explain_whenRentBindsHra_addsWhatWouldChangeIt() {
        // Given — T3-1: rent binds at 2,28,000; 3,72,000 more rent reaches the 6,00,000 received (W-326a, W-326b)
        TraceLine hra = hra().withCapResult(new CapResult(Money.of("228000"), "rent less one-tenth of salary",
                Optional.empty(), Optional.of(new Headroom(new BaseId("RENT_PAID"), Money.of("372000"),
                        Money.of("600000")))));

        // When / Then
        assertThat(ExplanationRenderer.explain(hra, PACK.explanations()))
                .endsWith("Paying ₹3,72,000 more in rent would raise it to ₹6,00,000.");
    }

    @Test
    void explain_whenTheInputIsNoLever_saysNothingMore() {
        // Given — the HRA received binds; receiving more saves no tax, so the content names no lever (W-326b C1a)
        TraceLine received = hra().withCapResult(new CapResult(Money.of("240000"), "allowance received",
                Optional.empty(), Optional.of(new Headroom(new BaseId("HRA_RECEIVED"), Money.of("1000"),
                        Money.of("241000")))));
        String withoutHeadroom = ExplanationRenderer.explain(hra().withCapResult(
                new CapResult(Money.of("240000"), "allowance received")), PACK.explanations());

        // When / Then
        assertThat(ExplanationRenderer.explain(received, PACK.explanations())).isEqualTo(withoutHeadroom);
    }

    @Test
    void explain_whenMorePaiseWouldBeNeeded_roundsUpToTheRupee() {
        // Given — 44,999.01 more rent rounds up to 45,000
        TraceLine hra = hra().withCapResult(new CapResult(Money.of("15000"), "rent less one-tenth of salary",
                Optional.empty(), Optional.of(new Headroom(new BaseId("RENT_PAID"), Money.of("44999.01"),
                        Money.of("60000")))));

        // When / Then
        assertThat(ExplanationRenderer.explain(hra, PACK.explanations()))
                .endsWith("Paying ₹45,000 more in rent would raise it to ₹60,000.");
    }
}
