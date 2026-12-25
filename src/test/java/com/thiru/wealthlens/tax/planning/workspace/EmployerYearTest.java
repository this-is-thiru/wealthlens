package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The employer's year in a draft (W-454a, D-1221): what it refuses on its own and against the draft. */
class EmployerYearTest {

    private static final TaxYearId TY_2026 = TaxYearId.of(2026);
    private static final DraftEntryIds.EntryIds IDS = DraftEntryIds.EntryIds.ofEmployments(1);
    private static final ComponentCode BASIC = new ComponentCode("BASIC");
    private static final EnteredFacts ONE_EMPLOYMENT = EnteredFacts.none().withEmployments(List.of(new Employment(
            List.of(new SalaryComponent(BASIC, Money.of("700000"))), false, EmployerKind.OTHER, false, Optional.empty())));

    @Test
    void requireFit_whenAJoinerHasTwoPayslipsAndARaise_accepts() {
        // Given — joined 1-9-2026; September and October paid, 18,000 deducted each; BASIC reckoned at 6,00,000 until 1-11-2026
        EmployerYear year = joiner(List.of(slip("2026-09-30"), slip("2026-10-31")));

        // When / Then
        assertThatCode(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026)).doesNotThrowAnyException();
    }

    @Test
    void requireFit_whenAPayslipFallsInAMonthAlreadyPaid_refusesNamingIt() {
        // Given
        EmployerYear year = joiner(List.of(slip("2026-09-30"), slip("2026-10-31"), slip("2026-10-15")));

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("/employerYears/0/payslips/2 must fall in a later month than /employerYears/0/payslips/1");
    }

    @Test
    void requireFit_whenProofsAreDueBeforeJoining_refusesNamingIt() {
        // Given — joined 1-9-2026, the cut-off 31-8-2026
        EmployerYear year = new EmployerYear("employment-0", Optional.of(LocalDate.parse("2026-09-01")), Optional.empty(), List.of(),
                List.of(), Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.of(LocalDate.parse("2026-08-31")));

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/proofsDueBy is outside the period with the employer");
    }

    @Test
    void requireFit_whenAPayslipIsBeforeJoining_refusesNamingIt() {
        // Given
        EmployerYear year = joiner(List.of(slip("2026-08-31")));

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/payslips/0 is paid outside the period with the employer");
    }

    @Test
    void requireFit_whenAPayslipIsAfterLeaving_refusesNamingIt() {
        // Given
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.of(LocalDate.parse("2026-06-15")),
                List.of(slip("2026-07-31")), List.of(), Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/payslips/0 is paid outside the period with the employer");
    }

    @Test
    void requireFit_whenADateIsOutsideTheTaxYear_refusesNamingIt() {
        // Given — 31-3-2026 is TY 2025-26's last day
        EmployerYear year = new EmployerYear("employment-0", Optional.of(LocalDate.parse("2026-03-31")), Optional.empty(), List.of(),
                List.of(), Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/joinedOn must fall in the tax year, 2026-04-01 to 2027-03-31");
    }

    @Test
    void requireFit_whenTheIdNamesNoEmployment_refuses() {
        // Given
        EmployerYear year = new EmployerYear("employment-1", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/employmentId employment-1 is not one of /entered/employments");
    }

    @Test
    void requireFit_whenTwoYearsNameOneEmployment_refusesTheSecond() {
        // Given
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year, year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/1/employmentId employment-0, which an earlier employer year already names");
    }

    @Test
    void requireFit_whenAChangeNamesAComponentNotEntered_refuses() {
        // Given
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(new EmployerYear.PayChange(
                LocalDate.parse("2027-03-01"), new ComponentCode("BONUS"), Money.ZERO)), Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/changes/0/code is not a component of employment employment-0");
    }

    @Test
    void new_whenLeftBeforeJoined_refuses() {
        // When / Then
        assertThatThrownBy(() -> new EmployerYear("employment-0", Optional.of(LocalDate.parse("2026-10-01")),
                Optional.of(LocalDate.parse("2026-09-30")), List.of(), List.of(), Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.empty()))
                .hasMessage("An employer's year cannot be left before it was joined");
    }

    @Test
    void requireFit_whenTheSharesAreSoldBeforeTheTaxYear_refusesNamingIt() {
        // Given
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(), Money.ZERO, true, Optional.of(LocalDate.parse("2026-03-31")), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/sharesFirstSoldOn cannot be before the tax year, 2026-04-01");
    }

    @Test
    void new_whenThePerquisiteValueCoveredIsNegative_refuses() {
        // When / Then
        assertThatThrownBy(() -> new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(), Money.of("-1"), false, Optional.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An employer year's perquisiteValueCovered may not be negative");
    }

    @Test
    void new_whenThePerquisiteValueCoveredIsAbsent_isNil() {
        // When
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(), null, false, Optional.empty(), Optional.empty());

        // Then
        assertThat(year.perquisiteValueCovered()).isEqualTo(Money.ZERO);
    }

    @Test
    void newPayslip_whenTheTaxDeductedIsNegative_refuses() {
        // When / Then
        assertThatThrownBy(() -> new EmployerYear.Payslip(LocalDate.parse("2026-09-30"), Money.of("-1")))
                .hasMessage("A payslip's tax deducted may not be negative");
    }

    @Test
    void read_whenAStoredEmployerYearPredatesW458AndW459_readsNilCoveredAndNoStartUp() {
        // Given — an employer year stored before perquisiteValueCovered and eligibleStartUp
        String stored = DraftInputsMapper.blank().replace("\"employerYears\":[]", "\"employerYears\":[{\"employmentId\":\"employment-0\"}]");

        // When
        EmployerYear year = DraftInputsMapper.read(stored).employerYears().getFirst();

        // Then
        assertThat(year.perquisiteValueCovered()).isEqualTo(Money.ZERO);
        assertThat(year.eligibleStartUp()).isFalse();
    }

    @Test
    void read_whenAStoredDraftHasNoEmployerYears_readsNone() {
        // Given — a draft stored before W-454a
        String stored = DraftInputsMapper.blank().replace(",\"employerYears\":[]", "");

        // When
        DraftInputs inputs = DraftInputsMapper.read(stored);

        // Then
        assertThat(stored).doesNotContain("employerYears");
        assertThat(inputs.employerYears()).isEmpty();
    }

    @Test
    void requireFit_whenATaxDeductedIsToldWithoutItsKind_refusesNamingIt() {
        // Given — other-head income told, with a tax deducted but not the kind TAX_DEDUCTED
        EmployerYear year = told(new EmployerYear.Particulars(LocalDate.parse("2026-08-01"),
                Set.of(FurnishedParticular.OTHER_HEAD_INCOME), Money.of("10000"), Money.ZERO));

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/particulars/0/taxDeducted is stated exactly when its kind is among the"
                        + " particulars, and is then more than nil");
    }

    @Test
    void requireFit_whenTaxCollectedIsAKindWithNoAmount_refusesNamingIt() {
        // Given
        EmployerYear year = told(new EmployerYear.Particulars(LocalDate.parse("2026-08-01"),
                Set.of(FurnishedParticular.TAX_COLLECTED), Money.ZERO, Money.ZERO));

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessageStartingWith("/employerYears/0/particulars/0/taxCollected is stated exactly when");
    }

    @Test
    void requireFit_whenAnotherEmployersSalaryIsToldWithOneEmployment_refusesNamingIt() {
        // Given
        EmployerYear year = told(new EmployerYear.Particulars(LocalDate.parse("2026-08-01"),
                Set.of(FurnishedParticular.OTHER_EMPLOYER_SALARY), Money.ZERO, Money.ZERO));

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/particulars/0/kinds tells another employer's salary, but"
                        + " /entered/employments holds no other employment");
    }

    @Test
    void requireFit_whenParticularsAreNotInDateOrder_refusesNamingTheLater() {
        // Given
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(income("2026-09-01"), income("2026-09-01")), Money.ZERO, false, Optional.empty(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/particulars/1/furnishedOn must be later than /employerYears/0/particulars/0");
    }

    @Test
    void requireFit_whenParticularsAreFurnishedBeforeJoining_refusesNamingThem() {
        // Given — joined 1-9-2026
        EmployerYear year = new EmployerYear("employment-0", Optional.of(LocalDate.parse("2026-09-01")), Optional.empty(), List.of(),
                List.of(), Optional.empty(), List.of(income("2026-08-31")), Money.ZERO, false, Optional.empty(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, IDS, TY_2026))
                .hasMessage("/employerYears/0/particulars/0/furnishedOn is outside the period with the employer");
    }

    @Test
    void particularsOn_whenFurnishedTwice_answersTheLatestOnOrBeforeTheDay() {
        // Given
        EmployerYear year = new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(income("2026-06-01"), income("2026-09-01")), Money.ZERO, false, Optional.empty(), Optional.empty());

        // When / Then
        assertThat(year.particularsOn(LocalDate.parse("2026-05-31"))).isEmpty();
        assertThat(year.particularsOn(LocalDate.parse("2026-08-31")).orElseThrow().furnishedOn())
                .isEqualTo(LocalDate.parse("2026-06-01"));
        assertThat(year.particularsOn(LocalDate.parse("2026-09-01")).orElseThrow().furnishedOn())
                .isEqualTo(LocalDate.parse("2026-09-01"));
    }

    @Test
    void credits_whenBothAreTold_sumsOnlyTheKindsAsked() {
        // Given
        EmployerYear.Particulars particulars = new EmployerYear.Particulars(LocalDate.parse("2026-08-01"),
                Set.of(FurnishedParticular.TAX_DEDUCTED, FurnishedParticular.TAX_COLLECTED), Money.of("10000"),
                Money.of("2500"));

        // When / Then
        assertThat(particulars.credits(particulars.kinds())).isEqualTo(Money.of("12500"));
        assertThat(particulars.credits(Set.of(FurnishedParticular.TAX_COLLECTED))).isEqualTo(Money.of("2500"));
        assertThat(particulars.credits(Set.of())).isEqualTo(Money.ZERO);
    }

    private static EmployerYear told(EmployerYear.Particulars particulars) {
        return new EmployerYear("employment-0", Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(),
                List.of(particulars), Money.ZERO, false, Optional.empty(), Optional.empty());
    }

    private static EmployerYear.Particulars income(String furnishedOn) {
        return new EmployerYear.Particulars(LocalDate.parse(furnishedOn), Set.of(FurnishedParticular.OTHER_HEAD_INCOME),
                Money.ZERO, Money.ZERO);
    }

    private static EmployerYear joiner(List<EmployerYear.Payslip> payslips) {
        return new EmployerYear("employment-0", Optional.of(LocalDate.parse("2026-09-01")), Optional.empty(), payslips,
                List.of(new EmployerYear.PayChange(LocalDate.parse("2026-11-01"), BASIC, Money.of("600000"))),
                Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.empty());
    }

    private static EmployerYear.Payslip slip(String paidOn) {
        return new EmployerYear.Payslip(LocalDate.parse(paidOn), Money.of("18000"));
    }
}
