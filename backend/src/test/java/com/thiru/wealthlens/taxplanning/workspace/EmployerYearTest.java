package com.thiru.wealthlens.taxplanning.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.input.EmployerKind;
import com.thiru.wealthlens.taxengine.input.Employment;
import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import com.thiru.wealthlens.taxengine.input.SalaryComponent;
import com.thiru.wealthlens.taxengine.rules.id.ComponentCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The employer's year in a draft (W-454a, D-1221): what it refuses on its own and against the draft. */
class EmployerYearTest {

    private static final TaxYearId TY_2026 = TaxYearId.of(2026);
    private static final ComponentCode BASIC = new ComponentCode("BASIC");
    private static final EnteredFacts ONE_EMPLOYMENT = EnteredFacts.none().withEmployments(List.of(new Employment(
            List.of(new SalaryComponent(BASIC, Money.of("700000"))), false, EmployerKind.OTHER, false, Optional.empty())));

    @Test
    void requireFit_whenAJoinerHasTwoPayslipsAndARaise_accepts() {
        // Given — joined 1-9-2026; September and October paid, 18,000 deducted each; BASIC reckoned at 6,00,000 until 1-11-2026
        EmployerYear year = joiner(List.of(slip("2026-09-30"), slip("2026-10-31")));

        // When / Then
        assertThatCode(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, TY_2026)).doesNotThrowAnyException();
    }

    @Test
    void requireFit_whenAPayslipFallsInAMonthAlreadyPaid_refusesNamingIt() {
        // Given
        EmployerYear year = joiner(List.of(slip("2026-09-30"), slip("2026-10-31"), slip("2026-10-15")));

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, TY_2026))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("/employerYears/0/payslips/2 must fall in a later month than /employerYears/0/payslips/1");
    }

    @Test
    void requireFit_whenAPayslipIsBeforeJoining_refusesNamingIt() {
        // Given
        EmployerYear year = joiner(List.of(slip("2026-08-31")));

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, TY_2026))
                .hasMessage("/employerYears/0/payslips/0 is paid outside the period with the employer");
    }

    @Test
    void requireFit_whenAPayslipIsAfterLeaving_refusesNamingIt() {
        // Given
        EmployerYear year = new EmployerYear(0, Optional.empty(), Optional.of(LocalDate.parse("2026-06-15")),
                List.of(slip("2026-07-31")), List.of(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, TY_2026))
                .hasMessage("/employerYears/0/payslips/0 is paid outside the period with the employer");
    }

    @Test
    void requireFit_whenADateIsOutsideTheTaxYear_refusesNamingIt() {
        // Given — 31-3-2026 is TY 2025-26's last day
        EmployerYear year = new EmployerYear(0, Optional.of(LocalDate.parse("2026-03-31")), Optional.empty(), List.of(),
                List.of(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, TY_2026))
                .hasMessage("/employerYears/0/joinedOn must fall in the tax year, 2026-04-01 to 2027-03-31");
    }

    @Test
    void requireFit_whenThePositionNamesNoEmployment_refuses() {
        // Given
        EmployerYear year = new EmployerYear(1, Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, TY_2026))
                .hasMessage("/employerYears/0/employment names employment 1 but /entered/employments holds 1");
    }

    @Test
    void requireFit_whenTwoYearsNameOneEmployment_refusesTheSecond() {
        // Given
        EmployerYear year = new EmployerYear(0, Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year, year), ONE_EMPLOYMENT, TY_2026))
                .hasMessage("/employerYears/1/employment names employment 0, which an earlier employer year already names");
    }

    @Test
    void requireFit_whenAChangeNamesAComponentNotEntered_refuses() {
        // Given
        EmployerYear year = new EmployerYear(0, Optional.empty(), Optional.empty(), List.of(), List.of(new EmployerYear.PayChange(
                LocalDate.parse("2027-03-01"), new ComponentCode("BONUS"), Money.ZERO)), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> EmployerYear.requireFit(List.of(year), ONE_EMPLOYMENT, TY_2026))
                .hasMessage("/employerYears/0/changes/0/code is not a component of employment 0");
    }

    @Test
    void new_whenLeftBeforeJoined_refuses() {
        // When / Then
        assertThatThrownBy(() -> new EmployerYear(0, Optional.of(LocalDate.parse("2026-10-01")),
                Optional.of(LocalDate.parse("2026-09-30")), List.of(), List.of(), Optional.empty()))
                .hasMessage("An employer's year cannot be left before it was joined");
    }

    @Test
    void newPayslip_whenTheTaxDeductedIsNegative_refuses() {
        // When / Then
        assertThatThrownBy(() -> new EmployerYear.Payslip(LocalDate.parse("2026-09-30"), Money.of("-1")))
                .hasMessage("A payslip's tax deducted may not be negative");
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

    private static EmployerYear joiner(List<EmployerYear.Payslip> payslips) {
        return new EmployerYear(0, Optional.of(LocalDate.parse("2026-09-01")), Optional.empty(), payslips,
                List.of(new EmployerYear.PayChange(LocalDate.parse("2026-11-01"), BASIC, Money.of("600000"))),
                Optional.empty());
    }

    private static EmployerYear.Payslip slip(String paidOn) {
        return new EmployerYear.Payslip(LocalDate.parse(paidOn), Money.of("18000"));
    }
}
