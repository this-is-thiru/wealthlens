package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.rules.definition.DeferredTaxPeriod;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.EmployerYear;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The runs and the spread with the year's estimate stubbed (W-454c, D-1227): the figures are the stubs', chosen so each
 * share is worked by hand below; the law behind the year's figure is EmployerEstimateIntegrationTest's.
 */
@ExtendWith(MockitoExtension.class)
class TdsProjectionServiceTest {

    @Mock
    private DraftService draftService;

    @Mock
    private EmployerEstimateService estimateService;

    @Mock
    private TaxLaw taxLaw;

    private TdsProjectionService service;

    private DraftService.OwnedDraft owned;

    private static final String EMAIL = "me@example.com";

    /** One employment, so the projection's employment id resolves (W-504b); its pay is the stubbed estimate's. */
    private static final EnteredFacts ONE_EMPLOYMENT = EnteredFacts.none()
            .withEmployments(List.of(new Employment(List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("2400000"))),
                    false, EmployerKind.OTHER, false, Optional.empty())));
    private static final LocalDate RAISE_KNOWN = LocalDate.parse("2026-11-01");

    @BeforeEach
    void setUp() {
        service = new TdsProjectionService(draftService, estimateService, taxLaw);
    }

    @Test
    void project_whenSixPayslipsArePaid_spreadsTheRestEvenlyOverTheSixRunsLeft() {
        // Given — the year 3,19,800; Apr – Sep 24,375 each = 1,46,250; (3,19,800 − 1,46,250) ÷ 6 = 28,925
        employerYear(Optional.empty(), Optional.empty(), payslips(4, 9, "24375"), List.of());
        yearIs("319800", "319800");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        assertThat(projection.runs()).hasSize(12);
        assertThat(projection.runs().get(5).source()).isEqualTo(TdsProjection.Run.Source.PAYSLIP);
        projection.runs().subList(6, 12).forEach(run -> {
            assertThat(run.source()).isEqualTo(TdsProjection.Run.Source.PROJECTED);
            assertThat(run.deduction()).isEqualTo(Money.of("28925"));
        });
        assertThat(projection.runs().get(6).on()).isEqualTo(LocalDate.parse("2026-10-31"));
        assertThat(projection.deducted()).isEqualTo(Money.of("146250"));
        assertThat(projection.projected()).isEqualTo(Money.of("173550"));
    }

    @Test
    void project_whenTheShareDoesNotDivideEvenly_sumsTheYearExactly() {
        // Given — the year 1,00,000 over 12 runs. April: 1,00,000 ÷ 12 = 8,333.33; May: 91,666.67 ÷ 11 = 8,333.33; each
        // later run spreads what is left over the runs left, so March takes the remainder and the year sums to 1,00,000
        employerYear(Optional.empty(), Optional.empty(), List.of(), List.of());
        yearIs("100000", "100000");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        assertThat(projection.runs().get(0).deduction()).isEqualTo(Money.of("8333.33"));
        assertThat(projection.runs().get(1).deduction()).isEqualTo(Money.of("8333.33"));
        assertThat(projection.projected()).isEqualTo(Money.of("100000"));
    }

    @Test
    void project_whenMoreWasDeductedThanTheYearsFigure_projectsNilThenSpreadsTheRaise() {
        // Given — Apr – Sep 30,000 each = 1,80,000; the year 1,50,800 until the raise is known on 1-11-2026, then 2,92,500.
        // October: nil, never negative. November on: (2,92,500 − 1,80,000) ÷ 5 = 22,500
        employerYear(Optional.empty(), Optional.empty(), payslips(4, 9, "30000"),
                List.of(new EmployerYear.PayChange(RAISE_KNOWN, new ComponentCode("BASIC"), Money.of("1800000"))));
        yearIs("150800", "292500");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        assertThat(projection.runs().get(6).deduction()).isEqualTo(Money.ZERO);
        projection.runs().subList(7, 12).forEach(run -> assertThat(run.deduction()).isEqualTo(Money.of("22500")));
        assertThat(projection.runs().get(7).changesKnownSince()).hasSize(1);
        assertThat(projection.runs().get(8).changesKnownSince()).isEmpty();
        assertThat(projection.deductibleForYear()).isEqualTo(Money.of("292500"));
    }

    @Test
    void project_whenTheEmployersKnowledgeChangesOnce_estimatesTheYearTwice() {
        // Given — twelve runs, one raise known on 1-11-2026: two states of what the employer knows
        employerYear(Optional.empty(), Optional.empty(), payslips(4, 9, "30000"),
                List.of(new EmployerYear.PayChange(RAISE_KNOWN, new ComponentCode("BASIC"), Money.of("1800000"))));
        yearIs("150800", "292500");

        // When
        service.project(EMAIL, "d-1", "employment-0");

        // Then
        verify(estimateService, times(2)).estimate(eq(EMAIL), eq(owned), eq(0), any(LocalDate.class));
    }

    @Test
    void project_whenAMonthBeforeTheLatestPayslipHasNone_showsItDeductingNil() {
        // Given — payslips for April and June only; May was paid without one, so it is not projected
        employerYear(Optional.empty(), Optional.empty(), List.of(payslip(4, "10000"), payslip(6, "10000")), List.of());
        yearIs("120000", "120000");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then — July on: (1,20,000 − 20,000) ÷ 9 = 11,111.11
        assertThat(projection.runs().get(1).source()).isEqualTo(TdsProjection.Run.Source.NO_PAYSLIP);
        assertThat(projection.runs().get(1).deduction()).isEqualTo(Money.ZERO);
        assertThat(projection.runs().get(3).source()).isEqualTo(TdsProjection.Run.Source.PROJECTED);
        assertThat(projection.runs().get(3).deduction()).isEqualTo(Money.of("11111.11"));
    }

    @Test
    void project_whenThePersonJoinsAndLeavesMidYear_runsOnlyTheMonthsWithTheEmployer() {
        // Given — joined 1-9-2026, left 15-1-2027: Sep – Jan, five runs, the last on the leaving day; 50,000 ÷ 5 = 10,000
        employerYear(Optional.of(LocalDate.parse("2026-09-01")), Optional.of(LocalDate.parse("2027-01-15")), List.of(),
                List.of());
        yearIs("50000", "50000");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        assertThat(projection.runs()).extracting(TdsProjection.Run::month).containsExactly(YearMonth.of(2026, 9),
                YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12), YearMonth.of(2027, 1));
        assertThat(projection.runs().get(4).on()).isEqualTo(LocalDate.parse("2027-01-15"));
        projection.runs().forEach(run -> assertThat(run.deduction()).isEqualTo(Money.of("10000")));
    }

    @Test
    void project_whenSomethingDeclaredIsUnprovedAtTheCutOff_showsTheRunsAfterItRising() {
        // Given — proofs due by 31-1-2027; as declared the year is 1,17,000 (9,750 a run), cut to the evidence 1,48,200;
        // Apr – Jan deduct 97,500, so Feb and Mar: (1,48,200 − 97,500) ÷ 2 = 25,350 against 9,750 as declared
        employerYear(Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.of(LocalDate.parse("2027-01-31")));
        when(estimateService.estimate(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class)))
                .thenAnswer(call -> estimate(call.getArgument(3, LocalDate.class).isAfter(LocalDate.parse("2027-01-31"))
                        ? "148200" : "117000"));
        when(estimateService.unprovedClaims(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class))).thenReturn(Money.of("100000"));

        // When — the as-declared runs reuse the estimates made before the cut-off: what the employer knows is the same
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then — the run on the cut-off day itself still takes the claims as declared, so only Feb and Mar rise
        TdsProjection.Unproved unproved = projection.unproved().orElseThrow();
        assertThat(unproved.amount()).isEqualTo(Money.of("100000"));
        assertThat(unproved.runs()).extracting(TdsProjection.Rise::month).containsExactly(YearMonth.of(2027, 2),
                YearMonth.of(2027, 3));
        assertThat(unproved.runs().get(0).ifProved()).isEqualTo(Money.of("9750"));
        assertThat(unproved.runs().get(0).ifNotProved()).isEqualTo(Money.of("25350"));
        assertThat(projection.runs().get(9).deduction()).isEqualTo(Money.of("9750"));
    }

    @Test
    void project_whenARaiseIsKnownOnlyAfterTheCutOff_estimatesThatStateAsDeclared() {
        // Given — a raise known on 1-3-2027, after the cut-off: the as-declared March run is a state no earlier run had
        employerYear(Optional.empty(), Optional.empty(), List.of(),
                List.of(new EmployerYear.PayChange(LocalDate.parse("2027-03-01"), new ComponentCode("BASIC"),
                        Money.of("1000000"))), Optional.of(LocalDate.parse("2027-01-31")));
        yearIs("117000", "117000");
        when(estimateService.estimateAsDeclared(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class)))
                .thenReturn(estimate("117000"));
        when(estimateService.unprovedClaims(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class))).thenReturn(Money.of("100000"));

        // When
        service.project(EMAIL, "d-1", "employment-0");

        // Then
        verify(estimateService).estimateAsDeclared(EMAIL, owned, 0, LocalDate.parse("2027-03-31"));
    }

    @Test
    void project_whenEverythingDeclaredIsEvidenced_hasNoHeadline() {
        // Given
        employerYear(Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.of(LocalDate.parse("2027-01-31")));
        yearIs("117000", "117000");
        when(estimateService.unprovedClaims(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class))).thenReturn(Money.ZERO);

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        assertThat(projection.unproved()).isEmpty();
        assertThat(projection.proofsDueBy()).contains(LocalDate.parse("2027-01-31"));
    }

    @Test
    void project_whenTheEmployerBearsTaxOnAPerquisite_spreadsOnlyTheRestOverThePay() {
        // Given — the year 60,000, of which the employer bears 6,000; no payslip: (60,000 − 6,000) ÷ 12 = 4,500
        employerYear(Optional.empty(), Optional.empty(), List.of(), List.of());
        EmployerEstimate year = new EmployerEstimate("employment-0", LocalDate.parse("2026-04-30"), "NEW_TAX_REGIME", Money.ZERO,
                Money.of("60000"), List.of(), Optional.empty(), Money.of("60000"), Money.of("60000"), Money.of("60000"),
                Money.of("6000"), Money.ZERO);
        when(estimateService.estimate(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class)))
                .thenReturn(year);

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then — 0 deducted + 54,000 projected + 6,000 borne = the year's 60,000
        projection.runs().forEach(run -> assertThat(run.deduction()).isEqualTo(Money.of("4500")));
        assertThat(projection.projected()).isEqualTo(Money.of("54000"));
        assertThat(projection.borneByEmployer()).isEqualTo(Money.of("6000"));
        assertThat(projection.deferral()).isEmpty();
        assertThat(projection.deductibleForYear()).isEqualTo(Money.of("60000"));
    }

    @Test
    void project_whenTheEmployerBearsTaxOnAPerquisite_carriesItEvenlyOnEveryRun() {
        // Given — the year 60,000, of which the employer bears 6,000; no payslip: 6,000 ÷ 12 = 500 a run, beside 4,500 from pay
        employerYear(Optional.empty(), Optional.empty(), List.of(), List.of());
        borneIs(on -> "6000");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        projection.runs().forEach(run -> {
            assertThat(run.borneByEmployer()).isEqualTo(Money.of("500"));
            assertThat(run.deduction()).isEqualTo(Money.of("4500"));
        });
        assertThat(borneOnRuns(projection)).isEqualTo(Money.of("6000"));
    }

    @Test
    void project_whenRunsArePaidByPayslip_carriesTheBorneTaxOnThemToo() {
        // Given — April to June paid; a payslip shows only what came out of pay, so each paid run carries 6,000 ÷ 12 = 500,
        // and July (6,000 − 1,500) ÷ 9 = 500
        employerYear(Optional.empty(), Optional.empty(), payslips(4, 6, "4500"), List.of());
        borneIs(on -> "6000");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        projection.runs().subList(0, 3).forEach(run -> {
            assertThat(run.source()).isEqualTo(TdsProjection.Run.Source.PAYSLIP);
            assertThat(run.borneByEmployer()).isEqualTo(Money.of("500"));
        });
        assertThat(projection.runs().get(3).borneByEmployer()).isEqualTo(Money.of("500"));
    }

    @Test
    void project_whenTheBorneTaxRisesMidYear_spreadsTheRiseOverTheRunsLeft() {
        // Given — a raise known on 1-10-2026 lifts the tax borne from 6,000 to 9,000: April – September 500 each = 3,000;
        // October on (9,000 − 3,000) ÷ 6 = 1,000
        employerYear(Optional.empty(), Optional.empty(), List.of(),
                List.of(new EmployerYear.PayChange(LocalDate.parse("2026-10-01"), new ComponentCode("BASIC"), Money.of("1800000"))));
        borneIs(on -> on.isBefore(LocalDate.parse("2026-10-01")) ? "6000" : "9000");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        projection.runs().subList(0, 6).forEach(run -> assertThat(run.borneByEmployer()).isEqualTo(Money.of("500")));
        projection.runs().subList(6, 12).forEach(run -> assertThat(run.borneByEmployer()).isEqualTo(Money.of("1000")));
        assertThat(borneOnRuns(projection)).isEqualTo(Money.of("9000"));
    }

    @Test
    void project_whenTheEmployerBearsNothing_carriesNilOnEveryRun() {
        // Given
        employerYear(Optional.empty(), Optional.empty(), List.of(), List.of());
        yearIs("120000", "120000");

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        projection.runs().forEach(run -> assertThat(run.borneByEmployer()).isEqualTo(Money.ZERO));
    }

    @Test
    void project_whenAnEligibleStartUpDefersTheShareTax_spreadsTheRestAndSaysWhatTheTimeRunsFrom() {
        // Given — the year 3,00,000, of which 90,000 deferred; no payslip: (3,00,000 − 90,000) ÷ 12 = 17,500
        employerYear(Optional.empty(), Optional.empty(), List.of(), List.of());
        Money deductible = Money.of("300000");
        EmployerEstimate year = new EmployerEstimate("employment-0", LocalDate.parse("2026-04-30"), "NEW_TAX_REGIME", Money.ZERO, deductible,
                List.of(), Optional.empty(), deductible, deductible, deductible, Money.ZERO, Money.of("90000"));
        when(estimateService.estimate(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class)))
                .thenReturn(year);
        when(taxLaw.startUpDeferralPeriod(TaxYearId.of(2026))).thenReturn(new DeferredTaxPeriod(60, 14));

        // When
        TdsProjection projection = service.project(EMAIL, "d-1", "employment-0");

        // Then
        projection.runs().forEach(run -> assertThat(run.deduction()).isEqualTo(Money.of("17500")));
        assertThat(projection.projected()).isEqualTo(Money.of("210000"));
        assertThat(projection.startUpTaxDeferred()).isEqualTo(Money.of("90000"));
        assertThat(projection.deferral()).contains(new TdsProjection.Deferral(LocalDate.parse("2027-03-31"), Optional.empty(),
                Optional.empty(), LocalDate.parse("2032-04-14"), TdsProjection.Deferral.Ending.PERIOD_ENDS));
    }

    @ParameterizedTest(name = "left {0}, sold {1}: due {2}, {3}")
    @CsvSource({
        // 31-3-2027 + 60 months = 31-3-2032, + 14 days
        ",, 2032-04-14, PERIOD_ENDS",
        // sold 10-1-2029 + 14 days
        ", 2029-01-10, 2029-01-24, SALE",
        // left 30-11-2026 + 14 days
        "2026-11-30,, 2026-12-14, LEAVING",
        // the leaving comes before the sale
        "2026-11-30, 2026-12-01, 2026-12-14, LEAVING",
        // a tie names the first in s.289(3)'s order
        "2026-11-30, 2026-11-30, 2026-12-14, SALE"
    })
    void project_whenTheDeferralEndsEarly_isDueFourteenDaysAfterTheEarliest(LocalDate leftOn, LocalDate soldOn, LocalDate dueBy,
            TdsProjection.Deferral.Ending because) {
        // Given — the year's rule: 60 months after the tax year's end, 14 days to pay
        startUpYear(Optional.ofNullable(leftOn), Optional.ofNullable(soldOn));

        // When
        TdsProjection.Deferral deferral = service.project(EMAIL, "d-1", "employment-0").deferral().orElseThrow();

        // Then
        assertThat(deferral.dueBy()).isEqualTo(dueBy);
        assertThat(deferral.dueBecause()).isEqualTo(because);
        assertThat(deferral.soldOn()).isEqualTo(Optional.ofNullable(soldOn));
    }

    /** One employer that is an eligible start-up deferring 90,000 of a 3,00,000 year, with a leaving and a sale. */
    private void startUpYear(Optional<LocalDate> leftOn, Optional<LocalDate> soldOn) {
        FilingDraft draft = new FilingDraft();
        draft.setTaxYearStart(2026);
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), leftOn, List.of(), List.of(), Optional.empty(), List.of(),
                Money.ZERO, true, soldOn, Optional.empty());
        owned = new DraftService.OwnedDraft(draft, new DraftInputs(ONE_EMPLOYMENT,
                new DraftInputs.Filing(null, null, List.of(), null, List.of(), Map.of(), null, null, null), LedgerSnapshot.empty(),
                null, null, null, List.of(year)));
        when(draftService.ownedDraft(EMAIL, "d-1")).thenReturn(owned);
        Money deductible = Money.of("300000");
        when(estimateService.estimate(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class)))
                .thenReturn(new EmployerEstimate("employment-0", LocalDate.parse("2026-04-30"), "NEW_TAX_REGIME", Money.ZERO, deductible,
                        List.of(), Optional.empty(), deductible, deductible, deductible, Money.ZERO, Money.of("90000")));
        when(taxLaw.startUpDeferralPeriod(TaxYearId.of(2026))).thenReturn(new DeferredTaxPeriod(60, 14));
    }

    private void employerYear(Optional<LocalDate> joinedOn, Optional<LocalDate> leftOn, List<EmployerYear.Payslip> payslips,
            List<EmployerYear.PayChange> changes) {
        employerYear(joinedOn, leftOn, payslips, changes, Optional.empty());
    }

    private void employerYear(Optional<LocalDate> joinedOn, Optional<LocalDate> leftOn, List<EmployerYear.Payslip> payslips,
            List<EmployerYear.PayChange> changes, Optional<LocalDate> proofsDueBy) {
        FilingDraft draft = new FilingDraft();
        draft.setTaxYearStart(2026);
        EmployerYear year = new EmployerYear("employment-0", joinedOn, leftOn, payslips, changes, Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), proofsDueBy);
        owned = new DraftService.OwnedDraft(draft, new DraftInputs(ONE_EMPLOYMENT,
                new DraftInputs.Filing(null, null, List.of(), null, List.of(), Map.of(), null, null, null), LedgerSnapshot.empty(),
                null, null, null, List.of(year)));
        when(draftService.ownedDraft(EMAIL, "d-1")).thenReturn(owned);
    }

    /** A year of 60,000 deductible, the employer bearing the figure {@code borne} gives for the run's day. */
    private void borneIs(Function<LocalDate, String> borne) {
        Money deductible = Money.of("60000");
        when(estimateService.estimate(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class)))
                .thenAnswer(call -> new EmployerEstimate("employment-0", LocalDate.parse("2026-04-30"), "NEW_TAX_REGIME", Money.ZERO,
                        deductible, List.of(), Optional.empty(), deductible, deductible, deductible,
                        Money.of(borne.apply(call.getArgument(3, LocalDate.class))), Money.ZERO));
    }

    private static Money borneOnRuns(TdsProjection projection) {
        return projection.runs().stream().map(TdsProjection.Run::borneByEmployer).reduce(Money.ZERO, Money::plus);
    }

    /** The year's deductible before 1-11-2026 and from it. */
    private void yearIs(String before, String after) {
        when(estimateService.estimate(eq(EMAIL), any(DraftService.OwnedDraft.class), anyInt(), any(LocalDate.class)))
                .thenAnswer(call -> estimate(call.getArgument(3, LocalDate.class).isBefore(RAISE_KNOWN) ? before : after));
    }

    private static EmployerEstimate estimate(String deductible) {
        Money year = Money.of(deductible);
        return new EmployerEstimate("employment-0", LocalDate.parse("2026-04-30"), "NEW_TAX_REGIME", Money.ZERO, year, List.of(),
                Optional.empty(), year, year, year, Money.ZERO, Money.ZERO);
    }

    private static List<EmployerYear.Payslip> payslips(int from, int to, String each) {
        List<EmployerYear.Payslip> payslips = new ArrayList<>();
        for (int month = from; month <= to; month++) {
            payslips.add(payslip(month, each));
        }
        return payslips;
    }

    private static EmployerYear.Payslip payslip(int month, String taxDeducted) {
        return new EmployerYear.Payslip(YearMonth.of(2026, month).atEndOfMonth(), Money.of(taxDeducted));
    }
}
