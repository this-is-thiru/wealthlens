package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.pipeline.AdvanceTaxPosition;
import com.thiru.wealthlens.tax.engine.pipeline.BusinessHead;
import com.thiru.wealthlens.tax.engine.pipeline.InterestAndFees;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.tax.engine.rules.definition.DefermentInterest;
import com.thiru.wealthlens.tax.engine.rules.definition.RefundInterest;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.ReasonCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Advance tax, the interest on it and on a late return, and the late-return fee (W-089c, W-112, D-446; 2025 ss.403 – 408,
 * 423 – 425, 428; 1961 ss.207 – 211, 234A – 234C, 234F; Rules 2026 r.269). Every figure is worked by hand in
 * {@code docs/modules/taxengine.md} §11 (W-089c): a bill of 1,00,000, tax at source 20,000, advance tax 30,000 on 15 September and 20,000 on
 * 15 March, the return due on 31 July after the year.
 */
class AdvanceTaxAndInterestTest {

    private static final RegimeCode REGIME = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final LocalDate UNDER_SIXTY = LocalDate.of(1985, 6, 15);

    private static RulePack pack(int year) {
        TaxYearId taxYear = TaxYearId.of(year);
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    /** The worked case's facts for the year beginning 1 April {@code year}, furnished as given. */
    private static FilingFacts filing(int year, Optional<LocalDate> furnishedOn, List<FilingFacts.Payment> selfAssessment) {
        return new FilingFacts(LocalDate.of(year + 1, 7, 31), furnishedOn,
                List.of(paid(LocalDate.of(year, 9, 15), "30000"), paid(LocalDate.of(year + 1, 3, 15), "20000")),
                Money.of("20000"), selfAssessment, Map.of(), Optional.empty(), Optional.empty());
    }

    private static FilingFacts.Payment paid(LocalDate on, String amount) {
        return new FilingFacts.Payment(on, Money.of(amount));
    }

    private static EngineInputs inputs(int year, FilingFacts filing, LocalDate asOf, LocalDate born) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        return new EngineInputs(taxYear, REGIME, TemporalContext.forTaxYear(taxYear, asOf), plain.entered(),
                new Individual(born, ResidentialStatus.RESIDENT, Optional.empty(), Optional.empty()), plain.family(),
                plain.ledgers(), plain.elections(), plain.capitalGains(), filing);
    }

    private static NodeResult advance(int year, String bill, EngineInputs inputs) {
        return advance(year, bill, "0", inputs);
    }

    private static NodeResult advance(int year, String bill, String businessIncome, EngineInputs inputs) {
        return NodeHarness.with(pack(year)).regime(REGIME).inputs(inputs).given(NodeIds.TAX_NETPAYABLE, Money.of(bill))
                .given(NodeIds.BUSINESS_INCOME, new BusinessHead(Money.of(businessIncome), Money.ZERO)).run(new AdvanceTaxNode());
    }

    private static NodeResult owed(int year, String bill, String totalIncome, EngineInputs inputs) {
        AdvanceTaxPosition position = (AdvanceTaxPosition) advance(year, bill, inputs).value();
        return NodeHarness.with(pack(year)).regime(REGIME).inputs(inputs).given(NodeIds.TAX_NETPAYABLE, Money.of(bill))
                .given(NodeIds.ADVANCE_TAX, position).given(NodeIds.ROUND_TOTALINCOME, Money.of(totalIncome))
                .run(new InterestAndFeeNode());
    }

    private static Map<RuleId, Money> byRule(NodeResult result) {
        return ((InterestAndFees) result.value()).items().stream()
                .collect(Collectors.toMap(InterestAndFees.Item::rule, InterestAndFees.Item::amount));
    }

    private static List<Severity> severities(NodeResult result) {
        return result.annotations().stream().map(TraceAnnotation::notices).flatMap(List::stream).map(Notice::severity).toList();
    }

    private static Optional<LocalDate> on(int y, int m, int d) {
        return Optional.of(LocalDate.of(y, m, d));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenTheWorkedCaseIsLiable_owesEachInstalmentLessWhatWasPaidByThen(int year) {
        // Given — 1,00,000 − 20,000 = 80,000; 15 / 45 / 75 / 100 % = 12,000 / 36,000 / 60,000 / 80,000
        EngineInputs inputs = inputs(year, filing(year, Optional.empty(), List.of()), LocalDate.of(year, 4, 1), UNDER_SIXTY);

        // When
        NodeResult advanced = advance(year, "100000", inputs);
        AdvanceTaxPosition position = (AdvanceTaxPosition) advanced.value();

        // Then — liable, and each instalment says what is still owed by its date (W-327e1)
        assertThat(advanced.trace()).extracting(TraceLine::reason).containsExactly(
                Optional.of(reason(ReasonCodes.ADVANCE_TAX_LIABLE)),
                Optional.of(owedBy(LocalDate.of(year, 6, 15))), Optional.of(owedBy(LocalDate.of(year, 9, 15))),
                Optional.of(owedBy(LocalDate.of(year, 12, 15))), Optional.of(owedBy(LocalDate.of(year + 1, 3, 15))));
        // and paid by then 0 / 30,000 / 30,000 / 50,000
        assertThat(position.liable()).isTrue();
        assertThat(position.amount()).isEqualTo(Money.of("80000"));
        assertThat(position.instalments()).containsExactly(
                new AdvanceTaxPosition.Instalment(LocalDate.of(year, 6, 15), Money.of("12000"), Money.ZERO, Money.of("12000")),
                new AdvanceTaxPosition.Instalment(LocalDate.of(year, 9, 15), Money.of("36000"), Money.of("30000"), Money.of("6000")),
                new AdvanceTaxPosition.Instalment(LocalDate.of(year, 12, 15), Money.of("60000"), Money.of("30000"), Money.of("30000")),
                new AdvanceTaxPosition.Instalment(LocalDate.of(year + 1, 3, 15), Money.of("80000"), Money.of("50000"),
                        Money.of("30000")));
    }

    @ParameterizedTest(name = "bill {0} → liable {1}")
    @CsvSource({"29999, false", "30000, true"})
    void evaluate_whenAdvanceTaxIsEitherSideOfTenThousand_isLiableFromTenThousand(String bill, boolean liable) {
        // Given — less 20,000 at source: 9,999 is below s.404's ₹10,000; 10,000 is "₹10000 or more"
        EngineInputs inputs = inputs(2026, filing(2026, Optional.empty(), List.of()), LocalDate.of(2026, 4, 1), UNDER_SIXTY);

        // When
        NodeResult advanced = advance(2026, bill, inputs);
        AdvanceTaxPosition position = (AdvanceTaxPosition) advanced.value();

        // Then — below, the reason names s.404's 10,000 (W-327e1)
        assertThat(position.liable()).isEqualTo(liable);
        assertThat(advanced.trace().getFirst().reason()).contains(liable ? reason(ReasonCodes.ADVANCE_TAX_LIABLE)
                : new Reason(ReasonCodes.ADVANCE_TAX_NOT_LIABLE_BELOW, Map.of("threshold",
                        new ReasonFact.MoneyFact(Money.of("10000")))));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenTheWorkedCaseIsFiledAMonthLate_chargesEachInterestAndTheFee(int year) {
        // Given — filed 31 August after a due date of 31 July
        EngineInputs inputs = inputs(year, filing(year, on(year + 1, 8, 31), List.of()), LocalDate.of(year + 1, 8, 31),
                UNDER_SIXTY);

        // When
        NodeResult result = owed(year, "100000", "1200000", inputs);

        // Then — 234A 30,000 × 1 % × 1 = 300; 234B 30,000 × 1 % × 5 = 1,500; 234C 360 + 0 + 900 + 300 = 1,560; fee 5,000
        assertThat(byRule(result)).containsExactlyInAnyOrderEntriesOf(Map.of(
                RuleIds.INT_LATE_RETURN, Money.of("300"), RuleIds.INT_ADVANCE_SHORTFALL, Money.of("1500"),
                RuleIds.INT_DEFERMENT, Money.of("1560"), RuleIds.FEE_LATE_RETURN, Money.of("5000")));
        assertThat(result.value().asMoney()).isEqualTo(Money.of("8360"));
        // and each line's reason (W-327e1): June short of 12 % of 80,000, September at 30,000 past 36 % (28,800), December
        // and March short; 234A one month from 1 August, 234B five from 1 April, both to 31 August; furnished late
        assertThat(reasons(result, RuleIds.INT_DEFERMENT)).containsExactly(
                dated(ReasonCodes.DEFERMENT_SHORT, LocalDate.of(year, 6, 15)),
                dated(ReasonCodes.DEFERMENT_PAID_ENOUGH, LocalDate.of(year, 9, 15)),
                dated(ReasonCodes.DEFERMENT_SHORT, LocalDate.of(year, 12, 15)),
                dated(ReasonCodes.DEFERMENT_SHORT, LocalDate.of(year + 1, 3, 15)));
        assertThat(reasons(result, RuleIds.INT_LATE_RETURN)).containsExactly(
                months(1, LocalDate.of(year + 1, 8, 1), LocalDate.of(year + 1, 8, 31)));
        assertThat(reasons(result, RuleIds.INT_ADVANCE_SHORTFALL)).containsExactly(
                months(5, LocalDate.of(year + 1, 4, 1), LocalDate.of(year + 1, 8, 31)));
        assertThat(reasons(result, RuleIds.FEE_LATE_RETURN)).containsExactly(
                dated(ReasonCodes.FEE_RETURN_FURNISHED_LATE, LocalDate.of(year + 1, 7, 31)));
    }

    /** The worked case's filing, revised on {@code revisedOn}. */
    private static FilingFacts revised(int year, LocalDate furnishedOn, LocalDate revisedOn) {
        FilingFacts first = filing(year, Optional.of(furnishedOn), List.of());
        return new FilingFacts(first.dueDate(), first.furnishedOn(), first.advanceTaxPaid(), first.taxAtSource(),
                first.selfAssessmentPaid(), first.declarations(), first.refundGrantedOn(),
                Optional.of(new FilingFacts.RevisedReturn(revisedOn, REGIME)));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenAReturnInTimeIsRevisedInJanuary_chargesTheRevisionFeeAndNothingForLateness(int year) {
        // Given — furnished 20 July, revised 10 January: the shortfall of 30,000 is settled then, ten months from 1 April
        EngineInputs inputs = inputs(year, revised(year, LocalDate.of(year + 1, 7, 20), LocalDate.of(year + 2, 1, 10)),
                LocalDate.of(year + 2, 1, 10), UNDER_SIXTY);

        // When
        NodeResult result = owed(year, "100000", "800000", inputs);

        // Then — 234A nil; 234B 30,000 × 1 % × 10 = 3,000; 234C 1,560 as filed; no late fee; the revision fee 5,000
        assertThat(byRule(result)).containsExactlyInAnyOrderEntriesOf(Map.of(
                RuleIds.INT_ADVANCE_SHORTFALL, Money.of("3000"), RuleIds.INT_DEFERMENT, Money.of("1560"),
                RuleIds.FEE_REVISED_RETURN, Money.of("5000")));
        assertThat(reasons(result, RuleIds.FEE_LATE_RETURN)).containsExactly(
                dated(ReasonCodes.FEE_RETURN_FURNISHED_IN_TIME, LocalDate.of(year + 1, 7, 31)));
        assertThat(reasons(result, RuleIds.FEE_REVISED_RETURN)).containsExactly(
                dated(ReasonCodes.FEE_RETURN_REVISED_LATE, LocalDate.of(year + 2, 1, 1)));
        // 1961 s.234-I counts from the assessment year's end; 2025 s.428(b) from the tax year's, which leaves nothing to say (C1a);
        // both say the assessment may have closed it
        assertThat(result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .filter(notice -> notice.relatedRules().contains(RuleIds.FEE_REVISED_RETURN))).hasSize(year == 2025 ? 2 : 1);
    }

    @Test
    void evaluate_whenALateReturnIsRevised_keepsItsOwnInterestAndFeeToTheFirstDay() {
        // Given — furnished 31 August 2026, a month late, and revised 10 January 2027
        EngineInputs inputs = inputs(2025, revised(2025, LocalDate.of(2026, 8, 31), LocalDate.of(2027, 1, 10)),
                LocalDate.of(2027, 1, 10), UNDER_SIXTY);

        // When / Then — 234A 300 to 31 August as in the worked case, not six months; 234B 3,000 to 10 January; both fees
        assertThat(byRule(owed(2025, "100000", "800000", inputs))).containsExactlyInAnyOrderEntriesOf(Map.of(
                RuleIds.INT_LATE_RETURN, Money.of("300"), RuleIds.INT_ADVANCE_SHORTFALL, Money.of("3000"),
                RuleIds.INT_DEFERMENT, Money.of("1560"), RuleIds.FEE_LATE_RETURN, Money.of("5000"),
                RuleIds.FEE_REVISED_RETURN, Money.of("5000")));
    }

    @ParameterizedTest(name = "TY {0}, revised {1}, income {2}: {3}")
    @CsvSource({"2025, 2026-12-31, 800000, 0", "2025, 2027-01-01, 800000, 5000", "2025, 2027-01-01, 500000, 1000",
        "2025, 2027-01-01, 500001, 5000", "2026, 2027-12-31, 800000, 0", "2026, 2028-01-01, 500000, 1000",
        "2026, 2028-01-01, 500001, 5000"})
    void evaluate_whenAReturnIsRevised_chargesTheFeeFromTheFirstOfJanuaryByTotalIncome(int year, LocalDate revisedOn, String income,
            String fee) {
        // Given
        EngineInputs inputs = inputs(year, revised(year, LocalDate.of(year + 1, 7, 20), revisedOn), revisedOn, UNDER_SIXTY);

        // When
        NodeResult result = owed(year, "100000", income, inputs);

        // Then
        assertThat(byRule(result).getOrDefault(RuleIds.FEE_REVISED_RETURN, Money.ZERO)).isEqualTo(Money.of(fee));
        assertThat(reasons(result, RuleIds.FEE_REVISED_RETURN)).hasSize(1);
    }

    private static List<Reason> reasons(NodeResult result, RuleId rule) {
        return result.trace().stream().filter(line -> line.rule().equals(rule)).map(line -> line.reason().orElseThrow())
                .toList();
    }

    private static Reason reason(ReasonCode code) {
        return new Reason(code, Map.of());
    }

    private static Reason dated(ReasonCode code, LocalDate date) {
        return new Reason(code, Map.of("date", new ReasonFact.DateFact(date)));
    }

    private static Reason owedBy(LocalDate date) {
        return dated(ReasonCodes.ADVANCE_TAX_STILL_OWED, date);
    }

    private static Reason months(int months, LocalDate from, LocalDate to) {
        return new Reason(ReasonCodes.INTEREST_FOR_MONTHS, Map.of("months", new ReasonFact.CountFact(months),
                "from", new ReasonFact.DateFact(from), "to", new ReasonFact.DateFact(to)));
    }

    @Test
    void evaluate_whenTheReturnIsNotYetFiled_runsTheInterestToTheAsOfDate() {
        // Given — unfiled on 6-11-2026: 234A 1-8 to 6-11 = 4 months; 234B 1-4 to 6-11 = 8 months (D-446 C2a)
        EngineInputs inputs = inputs(2025, filing(2025, Optional.empty(), List.of()), LocalDate.of(2026, 11, 6), UNDER_SIXTY);

        // When
        NodeResult result = owed(2025, "100000", "1200000", inputs);

        // Then — 1,200 + 2,400 + 1,560 + 5,000 = 10,160
        assertThat(byRule(result)).containsExactlyInAnyOrderEntriesOf(Map.of(
                RuleIds.INT_LATE_RETURN, Money.of("1200"), RuleIds.INT_ADVANCE_SHORTFALL, Money.of("2400"),
                RuleIds.INT_DEFERMENT, Money.of("1560"), RuleIds.FEE_LATE_RETURN, Money.of("5000")));
    }

    @Test
    void evaluate_whenComputedBeforeTheLateReturnSpanBegins_saysItIsNotYetDue() {
        // Given — TY 2026-27, unfiled, computed on 6-11-2026: the late-return span starts the day after 31-7-2027 (W-142a);
        // TY 2025-26 on the same day is already four months into its span, 1-8-2026 to 6-11-2026
        EngineInputs early = inputs(2026, filing(2026, Optional.empty(), List.of()), LocalDate.of(2026, 11, 6), UNDER_SIXTY);
        EngineInputs late = inputs(2025, filing(2025, Optional.empty(), List.of()), LocalDate.of(2026, 11, 6), UNDER_SIXTY);

        // When
        Optional<String> before = lateReturnText(owed(2026, "100000", "1200000", early));
        Optional<String> during = lateReturnText(owed(2025, "100000", "1200000", late));

        // Then
        assertThat(before).hasValue("not yet due: runs from 2027-08-01");
        assertThat(during).hasValue("4 months from 2026-08-01 to 2026-11-06");
        assertThat(reasons(owed(2026, "100000", "1200000", early), RuleIds.INT_LATE_RETURN)).containsExactly(new Reason(
                ReasonCodes.INTEREST_NOT_YET_DUE, Map.of("from", new ReasonFact.DateFact(LocalDate.of(2027, 8, 1)))));
        assertThat(reasons(owed(2025, "100000", "1200000", late), RuleIds.INT_LATE_RETURN))
                .containsExactly(months(4, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 11, 6)));
    }

    private static Optional<String> lateReturnText(NodeResult result) {
        return result.trace().stream().filter(line -> line.rule().equals(RuleIds.INT_LATE_RETURN)).findFirst()
                .flatMap(line -> line.limitedBy());
    }

    @Test
    void evaluate_whenPlanningInSeptember_chargesOnlyTheJuneInstalmentAlreadyMissed() {
        // Given — 1-9-2025: only 15 June has passed; nothing is due on the return yet
        EngineInputs inputs = inputs(2025, filing(2025, Optional.empty(), List.of()), LocalDate.of(2025, 9, 1), UNDER_SIXTY);

        // When
        NodeResult result = owed(2025, "100000", "1200000", inputs);

        // Then — 12,000 short at June × 3 % = 360; the other three dates not yet reached
        assertThat(byRule(result)).containsExactlyEntriesOf(Map.of(RuleIds.INT_DEFERMENT, Money.of("360")));
        assertThat(reasons(result, RuleIds.INT_DEFERMENT)).containsExactly(
                dated(ReasonCodes.DEFERMENT_SHORT, LocalDate.of(2025, 6, 15)),
                dated(ReasonCodes.DEFERMENT_NOT_YET_REACHED, LocalDate.of(2025, 9, 15)),
                dated(ReasonCodes.DEFERMENT_NOT_YET_REACHED, LocalDate.of(2025, 12, 15)),
                dated(ReasonCodes.DEFERMENT_NOT_YET_REACHED, LocalDate.of(2026, 3, 15)));
    }

    @Test
    void evaluate_whenBornOnTheFirstOfApril_isNotLiableByAgeThatYear() {
        // Given — born 1-4-1967: an age is reached the day before its anniversary (Prabhu Dayal Sesma, (1986) 4 SCC 59;
        // W-439), so 60 on 31-3-2027 and, with no business income, not liable for TY 2026-27 (S2 s.403(3))
        EngineInputs inputs = inputs(2026, filing(2026, on(2027, 7, 31), List.of()), LocalDate.of(2027, 7, 31),
                LocalDate.of(1967, 4, 1));

        // When
        NodeResult result = advance(2026, "100000", inputs);

        // Then
        assertThat(result.trace().getFirst().reason()).contains(new Reason(
                ReasonCodes.ADVANCE_TAX_NOT_LIABLE_BY_AGE, Map.of("age", new ReasonFact.CountFact(60))));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenASixtyFiveYearOldHasBusinessIncome_isLiable(int year) {
        // Given — 65 in the year, but with a 49,000 intraday profit (S2 s.403(3)(a); 1961 s.207(2)(a); W-448)
        EngineInputs inputs = inputs(year, filing(year, Optional.empty(), List.of()), LocalDate.of(year, 4, 1),
                LocalDate.of(year - 65, 6, 15));

        // When / Then — freed by age without the profit, liable with it
        assertThat(((AdvanceTaxPosition) advance(year, "100000", "0", inputs).value()).liable()).isFalse();
        assertThat(((AdvanceTaxPosition) advance(year, "100000", "49000", inputs).value()).liable()).isTrue();
    }

    @Test
    void evaluate_whenAResidentTurnsSixtyInTheYear_chargesNoAdvanceTaxInterest() {
        // Given — born 1-1-1965, 61 on 31-3-2026: not liable (1961 s.207(2)); late filing still owes 234A and the fee
        EngineInputs inputs = inputs(2025, filing(2025, on(2026, 8, 31), List.of()), LocalDate.of(2026, 8, 31),
                LocalDate.of(1965, 1, 1));

        // When
        NodeResult result = owed(2025, "100000", "1200000", inputs);

        // Then — 300 + 5,000; with the 30,000 balance the payable is 35,300
        assertThat(byRule(result)).containsExactlyInAnyOrderEntriesOf(Map.of(
                RuleIds.INT_LATE_RETURN, Money.of("300"), RuleIds.FEE_LATE_RETURN, Money.of("5000")));
        // and the reasons say so (W-327e1): not liable by age, so neither advance-tax interest runs
        assertThat(advance(2025, "100000", inputs).trace().getFirst().reason()).contains(new Reason(
                ReasonCodes.ADVANCE_TAX_NOT_LIABLE_BY_AGE, Map.of("age", new ReasonFact.CountFact(61))));
        assertThat(reasons(result, RuleIds.INT_DEFERMENT)).hasSize(4)
                .containsOnly(reason(ReasonCodes.INTEREST_NOT_LIABLE_TO_ADVANCE_TAX));
        assertThat(reasons(result, RuleIds.INT_ADVANCE_SHORTFALL))
                .containsExactly(reason(ReasonCodes.INTEREST_NOT_LIABLE_TO_ADVANCE_TAX));
    }

    @Test
    void evaluate_whenFiledOnTheDueDate_chargesNoLateInterestAndNoFee() {
        // Given — furnished 31-7-2026, the due date
        EngineInputs inputs = inputs(2025, filing(2025, on(2026, 7, 31), List.of()), LocalDate.of(2026, 7, 31), UNDER_SIXTY);

        // When
        NodeResult result = owed(2025, "100000", "1200000", inputs);

        // Then — 234B April to July = 4 months × 300 = 1,200; 234C 1,560
        assertThat(byRule(result)).containsExactlyInAnyOrderEntriesOf(Map.of(
                RuleIds.INT_ADVANCE_SHORTFALL, Money.of("1200"), RuleIds.INT_DEFERMENT, Money.of("1560")));
        // and in time (W-327e1): the fee's due date, and 234A's span from 1 August not begun on 31 July
        assertThat(reasons(result, RuleIds.FEE_LATE_RETURN)).containsExactly(
                dated(ReasonCodes.FEE_RETURN_FURNISHED_IN_TIME, LocalDate.of(2026, 7, 31)));
        assertThat(reasons(result, RuleIds.INT_LATE_RETURN)).containsExactly(new Reason(ReasonCodes.INTEREST_NOT_YET_DUE,
                Map.of("from", new ReasonFact.DateFact(LocalDate.of(2026, 8, 1)))));
    }

    @ParameterizedTest(name = "paid {0} → shortfall interest {1}")
    @CsvSource({"71999, 400", "72000, 0"})
    void evaluate_whenAdvanceTaxIsEitherSideOfNinetyPercent_chargesShortfallInterestBelowIt(String paid, String interest) {
        // Given — assessed 80,000; 90 % = 72,000, and s.234B runs only on "less than ninety per cent."
        FilingFacts filing = new FilingFacts(LocalDate.of(2026, 7, 31), on(2026, 8, 31),
                List.of(paid(LocalDate.of(2025, 9, 15), paid)), Money.of("20000"), List.of(), Map.of(), Optional.empty(), Optional.empty());
        EngineInputs inputs = inputs(2025, filing, LocalDate.of(2026, 8, 31), UNDER_SIXTY);

        // When
        NodeResult result = owed(2025, "100000", "1200000", inputs);

        // Then — 71,999: shortfall 8,001 → 8,000 × 1 % × 5 = 400; 72,000: nil
        assertThat(byRule(result).getOrDefault(RuleIds.INT_ADVANCE_SHORTFALL, Money.ZERO)).isEqualTo(Money.of(interest));
        assertThat(reasons(result, RuleIds.INT_ADVANCE_SHORTFALL)).containsExactly("0".equals(interest)
                ? reason(ReasonCodes.SHORTFALL_ADVANCE_TAX_PAID_ENOUGH)
                : months(5, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 8, 31)));
    }

    @Test
    void evaluate_whenTheAmountIsNotAMultipleOfAHundred_roundsItDownFirst() {
        // Given — bill 1,00,050: 234B shortfall 30,050 → 30,000 (r.269(c))
        EngineInputs inputs = inputs(2026, filing(2026, on(2027, 8, 31), List.of()), LocalDate.of(2027, 8, 31), UNDER_SIXTY);

        // When
        NodeResult result = owed(2026, "100050", "1200000", inputs);

        // Then — 30,000 × 1 % × 5 = 1,500, not 1,502.50
        assertThat(byRule(result)).containsEntry(RuleIds.INT_ADVANCE_SHORTFALL, Money.of("1500"));
    }

    @Test
    void evaluate_whenTaxIsPaidOnTheReturnEarly_stopsTheShortfallInterestOnIt() {
        // Given — the whole 30,000 paid on 10-6-2026 (s.234B(2)): 1-4 to 10-6 = 3 months, nothing after
        EngineInputs inputs = inputs(2025, filing(2025, on(2026, 8, 31), List.of(paid(LocalDate.of(2026, 6, 10), "30000"))),
                LocalDate.of(2026, 8, 31), UNDER_SIXTY);

        // When
        NodeResult result = owed(2025, "100000", "1200000", inputs);

        // Then — 30,000 × 1 % × 3 = 900
        assertThat(byRule(result)).containsEntry(RuleIds.INT_ADVANCE_SHORTFALL, Money.of("900"));
    }

    @ParameterizedTest(name = "TY {0}: late return {1}")
    @CsvSource({"2025, 600, false", "2026, 600, true"})
    void evaluate_whenFiledFiveDaysIntoAMonth_countsThePartMonthWhole(int year, String lateInterest, boolean oq39) {
        // Given — furnished 5 September: 1 August to 5 September is one month and five days → 2 months (D-446 C3a)
        EngineInputs inputs = inputs(year, filing(year, on(year + 1, 9, 5), List.of()), LocalDate.of(year + 1, 9, 5), UNDER_SIXTY);

        // When
        NodeResult result = owed(year, "100000", "1200000", inputs);

        // Then — 30,000 × 1 % × 2; 2025 s.423 does not say "part of a month", so TY 2026-27 says it read it so (OQ-39)
        assertThat(byRule(result)).containsEntry(RuleIds.INT_LATE_RETURN, Money.of(lateInterest));
        assertThat(result.annotations().stream().flatMap(a -> a.notices().stream())
                .anyMatch(n -> n.message().contains("OQ-39"))).isEqualTo(oq39);
    }

    @ParameterizedTest(name = "TY {0}: unverified notice {1}")
    @CsvSource({"2025, true", "2026, false"})
    void evaluate_whenInterestIsCharged_flagsTheUnreadRuleOnlyForTheYearThatRestsOnIt(int year, boolean flagged) {
        // Given — TY 2025-26's calculation row rests on Rules 1962 r.119A, not read (D-446 C4a)
        EngineInputs inputs = inputs(year, filing(year, on(year + 1, 8, 31), List.of()), LocalDate.of(year + 1, 8, 31), UNDER_SIXTY);

        // When
        NodeResult result = owed(year, "100000", "1200000", inputs);

        // Then
        assertThat(severities(result).contains(Severity.UNVERIFIED_RULE)).isEqualTo(flagged);
    }

    @ParameterizedTest(name = "TY {0}, income {1}: fee {2}")
    @CsvSource({"2025, 500000, 1000", "2025, 500001, 5000", "2026, 500000, 1000", "2026, 500001, 5000"})
    void evaluate_whenTotalIncomeIsAtTheLowerFeesLimit_chargesTheLowerFee(int year, String income, String fee) {
        // Given — "does not exceed ₹5,00,000", so 5,00,000 itself is the lower fee
        EngineInputs inputs = inputs(year, filing(year, on(year + 1, 8, 31), List.of()), LocalDate.of(year + 1, 8, 31), UNDER_SIXTY);

        // When
        NodeResult result = owed(year, "100000", income, inputs);

        // Then
        assertThat(byRule(result)).containsEntry(RuleIds.FEE_LATE_RETURN, Money.of(fee));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenTheBalanceHasInterestOnIt_roundsTheirSum(int year) {
        // Given — balance 30,000 with 8,360 of interest and fee (D-446 C5a)
        InterestAndFees owed = new InterestAndFees(List.of(
                new InterestAndFees.Item(RuleIds.INT_DEFERMENT, InterestAndFees.Kind.INTEREST, Money.of("3363")),
                new InterestAndFees.Item(RuleIds.FEE_LATE_RETURN, InterestAndFees.Kind.FEE, Money.of("5000"))), Optional.empty());

        // When
        NodeResult result = NodeHarness.with(pack(year)).regime(REGIME)
                .inputs(inputs(year, filing(year, Optional.empty(), List.of()), LocalDate.of(year, 4, 1), UNDER_SIXTY))
                .given(NodeIds.TAX_BALANCE, Money.of("30000"))
                .given(NodeIds.INTEREST_AND_FEES, owed).run(new RoundNetPayableNode());

        // Then — 38,363 to the nearest ₹10 = 38,360
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("38360")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void deferment_whenTheYearsPackIsRead_relievesTheFourIncomesTheSectionNamesPaidForBy31March(int year) {
        // Given — 2025 s.425(4)(a)(i) – (iv), (b) and 1961 s.234C(1) first proviso (a) – (d): capital gains, winnings,
        // first-time business income and dividends, their tax paid by 31 March
        RulePack pack = pack(year);

        // When
        DefermentInterest rule = (DefermentInterest) pack.rule(RuleIds.INT_DEFERMENT)
                .versionAt(TemporalContext.forTaxYear(TaxYearId.of(year), LocalDate.of(year, 4, 1))).definition()
                .orElseThrow();

        // Then
        assertThat(rule.relievedIncomes()).containsExactly(DefermentInterest.RelievedIncome.CAPITAL_GAINS,
                DefermentInterest.RelievedIncome.WINNINGS, DefermentInterest.RelievedIncome.FIRST_TIME_BUSINESS_INCOME,
                DefermentInterest.RelievedIncome.DIVIDEND);
        assertThat(rule.relievedIfPaidBy()).isEqualTo(MonthDay.of(3, 31));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void refund_whenTheYearsPackIsRead_addsHalfAPerCentAMonthAndNoneBelowATenth(int year) {
        // Given — 2025 s.437(1), (2) and 1961 s.244A(1)(a), (aa), proviso: 0.5 % for every month or part, none below 10 %
        RulePack pack = pack(year);

        // When
        RefundInterest rule = (RefundInterest) pack.rule(RuleIds.INT_REFUND)
                .versionAt(TemporalContext.forTaxYear(TaxYearId.of(year), LocalDate.of(year, 4, 1))).definition()
                .orElseThrow();

        // Then
        assertThat(rule.perMonth()).isEqualTo(Rate.percent("0.5"));
        assertThat(rule.noInterestBelowShare()).isEqualTo(Rate.percent("10"));
    }

    @Test
    void asMoney_whenARefundCarriesInterest_leavesItOutOfWhatIsOwed() {
        // Given — 1,560 of deferment owed and 366 added to a refund (W-112b C4a)
        InterestAndFees items = new InterestAndFees(List.of(
                new InterestAndFees.Item(RuleIds.INT_DEFERMENT, InterestAndFees.Kind.INTEREST, Money.of("1560")),
                new InterestAndFees.Item(RuleIds.INT_REFUND, InterestAndFees.Kind.RECEIVABLE, Money.of("366"))), Optional.empty());

        // When / Then
        assertThat(items.asMoney()).isEqualTo(Money.of("1560"));
    }
}
