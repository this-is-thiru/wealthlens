package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.EmployerShareAllotment;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FairMarketValueBasis;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.rules.definition.EvidencedClaim;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.EmployerYear;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * One employer's estimate with the engine stubbed (W-454b1, W-454b2; D-1223 – D-1225): what it refuses before computing,
 * and how the floor takes the year's lowering particulars as data — the figures are the stubs', not law.
 */
@ExtendWith(MockitoExtension.class)
class EmployerEstimateServiceTest {

    @Mock
    private DraftService draftService;

    @Mock
    private EngineInputsAssembler assembler;

    @Mock
    private TaxCalculator taxCalculator;

    @Mock
    private TaxLaw taxLaw;

    @Mock
    private ParticularsOnFile particularsOnFile;

    private EmployerEstimateService service;

    private FilingDraft draft;

    private static final String EMAIL = "me@example.com";

    /** One employment, so the estimate's employment id resolves (W-504b); its pay is the stubbed engine's. */
    private static final EnteredFacts ONE_EMPLOYMENT = EnteredFacts.none()
            .withEmployments(List.of(new Employment(List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("2400000"))),
                    false, EmployerKind.OTHER, false, Optional.empty())));

    @BeforeEach
    void setUp() {
        // 4-12-2026 in TY 2026-27
        Clock clock = Clock.fixed(Instant.parse("2026-12-04T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        service = new EmployerEstimateService(draftService, assembler, taxCalculator, taxLaw, particularsOnFile, clock);
        draft = new FilingDraft();
        draft.setTaxYearStart(2026);
    }

    @Test
    void estimate_whenToldReliefIsNotAmongTheYearsLoweringParticulars_holdsTheFloor() {
        // Given — own salary's bill 1,00,000; with the relief told 80,000; the year lets only the loss and credits lower it
        told(Set.of(FurnishedParticular.SALARY_ARREARS_RELIEF), Money.ZERO);
        when(taxLaw.particularsLoweringSalaryDeduction(TaxYearId.of(2026))).thenReturn(Set.of(
                FurnishedParticular.HOUSE_PROPERTY_LOSS, FurnishedParticular.TAX_DEDUCTED, FurnishedParticular.TAX_COLLECTED));
        bill(Set.of(), "100000");
        bill(Set.of(FurnishedParticular.SALARY_ARREARS_RELIEF), "80000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        assertThat(estimate.taxForYear()).isEqualTo(Money.of("100000"));
        assertThat(estimate.deductibleBeforeFloor()).isEqualTo(Money.of("80000"));
        assertThat(estimate.lowestDeductible()).isEqualTo(Money.of("100000"));
        assertThat(estimate.deductibleForYear()).isEqualTo(Money.of("100000"));
    }

    @Test
    void estimate_whenToldReliefIsAmongTheYearsLoweringParticulars_lowersTheDeduction() {
        // Given — the same figures, in a year whose list holds the relief (as TY 2025-26's does)
        told(Set.of(FurnishedParticular.SALARY_ARREARS_RELIEF), Money.ZERO);
        when(taxLaw.particularsLoweringSalaryDeduction(TaxYearId.of(2026))).thenReturn(Set.of(
                FurnishedParticular.HOUSE_PROPERTY_LOSS, FurnishedParticular.TAX_DEDUCTED, FurnishedParticular.TAX_COLLECTED,
                FurnishedParticular.SALARY_ARREARS_RELIEF));
        bill(Set.of(), "100000");
        bill(Set.of(FurnishedParticular.SALARY_ARREARS_RELIEF), "80000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        assertThat(estimate.lowestDeductible()).isEqualTo(Money.of("80000"));
        assertThat(estimate.deductibleForYear()).isEqualTo(Money.of("80000"));
    }

    @Test
    void estimate_whenOtherIncomeAndTaxDeductedAreTold_raisesByTheIncomeAndTakesOffTheCredit() {
        // Given — with the income 1,20,000 less 10,000 told = 1,10,000; the floor counts only the credit:
        // 1,00,000 − 10,000 = 90,000
        Set<FurnishedParticular> kinds = Set.of(FurnishedParticular.OTHER_HEAD_INCOME, FurnishedParticular.TAX_DEDUCTED);
        told(kinds, Money.of("10000"));
        when(taxLaw.particularsLoweringSalaryDeduction(TaxYearId.of(2026))).thenReturn(Set.of(
                FurnishedParticular.HOUSE_PROPERTY_LOSS, FurnishedParticular.TAX_DEDUCTED, FurnishedParticular.TAX_COLLECTED));
        bill(Set.of(), "100000");
        bill(kinds, "120000");
        bill(Set.of(FurnishedParticular.TAX_DEDUCTED), "100000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        assertThat(estimate.deductibleBeforeFloor()).isEqualTo(Money.of("110000"));
        assertThat(estimate.lowestDeductible()).isEqualTo(Money.of("90000"));
        assertThat(estimate.deductibleForYear()).isEqualTo(Money.of("110000"));
    }

    @Test
    void estimate_whenTheDayIsBeforeAnythingWasTold_answersTheOwnSalaryAlone() {
        // Given — told on 1-8-2026, estimated on 31-7-2026
        told(Set.of(FurnishedParticular.SALARY_ARREARS_RELIEF), Money.ZERO);
        bill(Set.of(), "100000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-07-31")));

        // Then — nothing covered, so the employer bears nil and the trace is never read
        assertThat(estimate.particulars()).isEmpty();
        assertThat(estimate.deductibleForYear()).isEqualTo(Money.of("100000"));
        assertThat(estimate.perquisiteTaxBorne()).isEqualTo(Money.ZERO);
        verify(taxLaw, never()).particularsLoweringSalaryDeduction(TaxYearId.of(2026));
    }

    @Test
    void estimate_whenTheDayIsAfterTheTaxYear_refuses() {
        // Given
        when(draftService.ownedDraft(EMAIL, "d-1")).thenReturn(new DraftService.OwnedDraft(draft, inputs(ONE_EMPLOYMENT,
                List.of())));

        // When / Then
        assertThatThrownBy(() -> service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2027-04-01"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("asOf must fall in the draft's tax year, 2026-04-01 to 2027-03-31")
                .extracting("facts").isEqualTo(new EstimateRefusal(EstimateRefusal.Reason.DAY_OUTSIDE_TAX_YEAR,
                        Optional.of(LocalDate.of(2026, 4, 1)), Optional.of(LocalDate.of(2027, 3, 31))));
        verifyNoInteractions(taxCalculator);
    }

    @Test
    void estimate_whenTheDraftHasNoSuchEmployment_refuses() {
        // Given — a draft with no employment
        when(draftService.ownedDraft(EMAIL, "d-1")).thenReturn(new DraftService.OwnedDraft(draft, inputs(EnteredFacts.none(),
                List.of())));

        // When / Then — today, 4-12-2026, is in the year; the draft has no employment
        assertThatThrownBy(() -> service.estimate(EMAIL, "d-1", "employment-0", Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The draft has no employment employment-0")
                .extracting("facts").isEqualTo(new EstimateRefusal(EstimateRefusal.Reason.NO_SUCH_EMPLOYMENT, Optional.empty(), Optional.empty()));
        verifyNoInteractions(taxCalculator);
    }

    /** The draft: one employment, its employer told {@code kinds} on 1-8-2026; the new regime is the year's default. */
    @Test
    void estimate_whenTheDayIsTheProofsCutOff_takesTheClaimsAsDeclared() {
        // Given — proofs due by 1-11-2026; on that day the employer still counts the claims as declared
        proofsDueBy(LocalDate.parse("2026-11-01"));
        bill(Set.of(), "100000");

        // When
        service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        verify(taxLaw, never()).claimsEvidencedForSalaryDeduction(any());
    }

    @Test
    void estimate_whenTheDayIsAfterTheProofsCutOff_cutsTheYearsEvidencedClaims() {
        // Given — the day after the cut-off the claims the year's table reaches count only as evidenced
        proofsDueBy(LocalDate.parse("2026-11-01"));
        when(taxLaw.claimsEvidencedForSalaryDeduction(TaxYearId.of(2026))).thenReturn(Set.of(EvidencedClaim.CHAPTER_VIII));
        bill(Set.of(), "100000");

        // When
        service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-02")));

        // Then
        verify(taxLaw).claimsEvidencedForSalaryDeduction(TaxYearId.of(2026));
    }

    @Test
    void estimate_whenTheEmployerCoversPartOfThePerquisites_bearsTheTaxAtItsAverageRate() {
        // Given — total income 12,00,000, bill 60,000: 5 %; perquisites valued 1,00,000 + 50,000 = 1,50,000; the base's
        // 10,50,000 is another node's. Covered 1,20,000 × 5 % = 6,000
        covers("120000");
        ownComputation("1200000", "60000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        assertThat(estimate.deductibleForYear()).isEqualTo(Money.of("60000"));
        assertThat(estimate.perquisiteTaxBorne()).isEqualTo(Money.of("6000"));
    }

    @Test
    void estimate_whenTheValueCoveredExceedsThePerquisites_bearsTheTaxOnThePerquisitesOnly() {
        // Given — covered 2,00,000, but the perquisites come to 1,50,000: 1,50,000 × 5 % = 7,500
        covers("200000");
        ownComputation("1200000", "60000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        assertThat(estimate.perquisiteTaxBorne()).isEqualTo(Money.of("7500"));
    }

    @Test
    void estimate_whenAnEligibleStartUpAllotsShares_defersTheTaxTheyAdd() {
        // Given — the bill with the shares 3,00,000, without them 2,10,000: 90,000 deferred (ITR Part B-TTI 8b = 8 − 8a)
        allots(true);
        billOfView(1, "300000");
        billOfView(0, "210000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        assertThat(estimate.taxForYear()).isEqualTo(Money.of("300000"));
        assertThat(estimate.deductibleForYear()).isEqualTo(Money.of("300000"));
        assertThat(estimate.startUpTaxDeferred()).isEqualTo(Money.of("90000"));
    }

    @Test
    void estimate_whenTheEmployerIsNotAnEligibleStartUp_defersNothingAndComputesOnce() {
        // Given — the same shares, from an employer that is not an eligible start-up
        allots(false);
        billOfView(1, "300000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        assertThat(estimate.startUpTaxDeferred()).isEqualTo(Money.ZERO);
        verify(taxCalculator, times(1)).compute(any());
    }

    @Test
    void estimate_whenAStartUpAlsoCoversPerquisites_capsTheCoverAtThePerquisitesLessTheShares() {
        // Given — own: total income 12,00,000, bill 60,000 (5 %), perquisites 1,50,000 of which the shares are 1,00,000;
        // without the shares: perquisites 50,000. Covered 1,20,000 is cut to 50,000: 50,000 × 5 % = 2,500
        allots(true, "120000");
        viewWithPerquisites(1, "1200000", "60000", "150000");
        viewWithPerquisites(0, "1100000", "45000", "50000");

        // When
        EmployerEstimate estimate = service.estimate(EMAIL, "d-1", "employment-0", Optional.of(LocalDate.parse("2026-11-01")));

        // Then
        assertThat(estimate.perquisiteTaxBorne()).isEqualTo(Money.of("2500"));
        assertThat(estimate.startUpTaxDeferred()).isEqualTo(Money.of("15000"));
    }

    private void viewWithPerquisites(int allotments, String totalIncome, String bill, String perquisites) {
        EngineInputs inputs = mock(EngineInputs.class);
        ComputedTax tax = mock(ComputedTax.class);
        Money zero = Money.ZERO;
        when(assembler.forEmployer(eq(EMAIL), any(), any(), any(),
                argThat(view -> view != null && view.shareAllotments().size() == allotments), eq(Set.of()))).thenReturn(inputs);
        when(taxCalculator.compute(inputs)).thenReturn(tax);
        when(tax.figures()).thenReturn(new ComputedTax.Figures(Money.of(totalIncome), Money.of(bill), zero, zero, zero, zero));
        if (allotments == 0) {
            when(tax.workings()).thenReturn(new ComputedTax.Workings(List.of(step(1, "salary.perquisites", perquisites)),
                    List.of(), List.of()));
        }
    }

    private void allots(boolean eligibleStartUp) {
        allots(eligibleStartUp, "0");
    }

    /** The draft: one employment whose employer allotted 1,000 shares on 1-9-2026, an eligible start-up or not. */
    private void allots(boolean eligibleStartUp, String covered) {
        LocalDate allotted = LocalDate.parse("2026-09-01");
        Employment employment = new Employment(List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("2400000"))),
                false, EmployerKind.OTHER, false, Optional.empty());
        EmployerShareAllotment shares = new EmployerShareAllotment(0, allotted, allotted, 1000, Money.ZERO,
                new FairMarketValueBasis.MerchantBankerValue(Money.of("100"), allotted));
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(), Money.of(covered), eligibleStartUp, Optional.empty(), Optional.empty());
        when(draftService.ownedDraft(EMAIL, "d-1")).thenReturn(new DraftService.OwnedDraft(draft, inputs(EnteredFacts.none()
                .withEmployments(List.of(employment)).withShareAllotments(List.of(shares)), List.of(year))));
        when(taxLaw.defaultRegime(TaxYearId.of(2026))).thenReturn(new RegimeCode("NEW_TAX_REGIME"));
    }

    /** The bill the engine answers for the employer's own view holding {@code allotments} share allotments. */
    private void billOfView(int allotments, String amount) {
        EngineInputs inputs = mock(EngineInputs.class);
        ComputedTax tax = mock(ComputedTax.class);
        Money zero = Money.ZERO;
        when(assembler.forEmployer(eq(EMAIL), any(), any(), any(),
                argThat(view -> view != null && view.shareAllotments().size() == allotments), eq(Set.of()))).thenReturn(inputs);
        when(taxCalculator.compute(inputs)).thenReturn(tax);
        when(tax.figures()).thenReturn(new ComputedTax.Figures(zero, Money.of(amount), zero, zero, zero, zero));
    }

    /** The draft: one employment, its employer covering {@code value} of perquisites; nothing told. */
    private void covers(String value) {
        Employment employment = new Employment(List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("1050000"))),
                false, EmployerKind.OTHER, false, Optional.empty());
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(), Money.of(value), false, Optional.empty(), Optional.empty());
        when(draftService.ownedDraft(EMAIL, "d-1")).thenReturn(new DraftService.OwnedDraft(draft,
                inputs(EnteredFacts.none().withEmployments(List.of(employment)), List.of(year))));
        when(taxLaw.defaultRegime(TaxYearId.of(2026))).thenReturn(new RegimeCode("NEW_TAX_REGIME"));
    }

    /** The employer's own computation: its total income and bill, a base line and two perquisite lines. */
    private void ownComputation(String totalIncome, String bill) {
        EngineInputs inputs = mock(EngineInputs.class);
        ComputedTax tax = mock(ComputedTax.class);
        Money zero = Money.ZERO;
        when(assembler.forEmployer(eq(EMAIL), any(), any(), any(), any(), eq(Set.of()))).thenReturn(inputs);
        when(taxCalculator.compute(inputs)).thenReturn(tax);
        when(tax.figures()).thenReturn(new ComputedTax.Figures(Money.of(totalIncome), Money.of(bill), zero, zero, zero, zero));
        when(tax.workings()).thenReturn(new ComputedTax.Workings(List.of(
                step(1, "salary.base", "1050000"), step(2, "salary.perquisites", "100000"),
                step(3, "salary.perquisites", "50000")), List.of(), List.of()));
    }

    private static ComputedTax.Step step(int sequence, String node, String out) {
        return new ComputedTax.Step(sequence, node, "RULE", "INCOME", "", Optional.empty(), Optional.of(Money.of(out)), "");
    }

    private void proofsDueBy(LocalDate cutOff) {
        Employment employment = new Employment(List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("2400000"))),
                false, EmployerKind.OTHER, false, Optional.empty());
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(), Money.ZERO, false, Optional.empty(), Optional.of(cutOff));
        when(draftService.ownedDraft(EMAIL, "d-1")).thenReturn(new DraftService.OwnedDraft(draft,
                inputs(EnteredFacts.none().withEmployments(List.of(employment)), List.of(year))));
        when(taxLaw.defaultRegime(TaxYearId.of(2026))).thenReturn(new RegimeCode("NEW_TAX_REGIME"));
    }

    private void told(Set<FurnishedParticular> kinds, Money taxDeducted) {
        Employment employment = new Employment(List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("2400000"))),
                false, EmployerKind.OTHER, false, Optional.empty());
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(new EmployerYear.Particulars(LocalDate.parse("2026-08-01"), kinds, taxDeducted, Money.ZERO)), Money.ZERO, false, Optional.empty(), Optional.empty());
        when(draftService.ownedDraft(EMAIL, "d-1")).thenReturn(new DraftService.OwnedDraft(draft,
                inputs(EnteredFacts.none().withEmployments(List.of(employment)), List.of(year))));
        when(taxLaw.defaultRegime(TaxYearId.of(2026))).thenReturn(new RegimeCode("NEW_TAX_REGIME"));
    }

    /** The bill the engine answers for the view built with {@code told}. */
    private void bill(Set<FurnishedParticular> told, String amount) {
        EngineInputs inputs = mock(EngineInputs.class);
        ComputedTax tax = mock(ComputedTax.class);
        Money zero = Money.ZERO;
        when(assembler.forEmployer(eq(EMAIL), any(), any(), any(), any(), eq(told))).thenReturn(inputs);
        when(taxCalculator.compute(inputs)).thenReturn(tax);
        when(tax.figures()).thenReturn(new ComputedTax.Figures(zero, Money.of(amount), zero, zero, zero, zero));
    }

    private static DraftInputs inputs(EnteredFacts entered, List<EmployerYear> years) {
        return new DraftInputs(entered, new DraftInputs.Filing(null, null, List.of(), null, List.of(), Map.of(), null, null, null),
                LedgerSnapshot.empty(), null, null, null, years);
    }
}
