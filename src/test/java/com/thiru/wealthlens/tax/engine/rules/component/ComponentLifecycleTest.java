package com.thiru.wealthlens.tax.engine.rules.component;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.registry.Provenance;
import com.thiru.wealthlens.tax.engine.rules.registry.VerificationLevel;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import java.net.URI;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Component validity, and the invariants that stop a registry row being quietly useless.
 */
class ComponentLifecycleTest {

    private static final ComponentCode HRA = new ComponentCode("HRA");
    private static final RuleId SAL_HRA_001 = new RuleId("SAL-HRA-001");
    private static final RuleId SAL_HRA_004 = new RuleId("SAL-HRA-004");

    private static Provenance provenance() {
        return new Provenance(
                URI.create("https://egazette.gov.in/WriteReadData/2026/271092.pdf"),
                "Income-tax Rules 2026, r.279(1)",
                LocalDate.of(2026, 9, 19),
                VerificationLevel.SOURCE_CHECKED,
                null);
    }

    private static ComponentDefinition hra(ComponentLifecycle lifecycle, Set<RuleId> feedsInto, boolean informational) {
        return new ComponentDefinition(
                HRA,
                "House rent allowance",
                Optional.of(HeadCode.SALARIES),
                ComponentKind.SALARY,
                CashNature.CASH,
                feedsInto,
                Set.of(new SalaryBaseInclusion(SAL_HRA_004, false)),
                informational,
                lifecycle,
                provenance(), Liquidity.NONE);
    }

    private static ComponentDefinition hra() {
        return hra(ComponentLifecycle.openEndedFrom(LocalDate.of(2020, 4, 1)), Set.of(SAL_HRA_001), false);
    }

    @Nested
    @DisplayName("lifecycle validity")
    class Validity {

        @Test
        void aComponentIsLiveInAYearItsValidityCovers() {
            assertThat(hra().lifecycle().isLiveIn(new TaxYearId(2026))).isTrue();
        }

        @Test
        void aWithdrawnComponentIsNotLiveAfterwards() {
            ComponentLifecycle withdrawn = new ComponentLifecycle(
                    DateRange.between(LocalDate.of(2020, 4, 1), LocalDate.of(2025, 3, 31)));

            assertThat(withdrawn.isLiveIn(new TaxYearId(2024))).isTrue();
            assertThat(withdrawn.isLiveIn(new TaxYearId(2026))).isFalse();
        }

        @Test
        void isLiveIn_whenValidFromInsideTheYear_isLiveThatYear() {
            // Given — in force from 1 October 2026, inside 2026-27 (W-489b, W-351c C-8)
            ComponentLifecycle fromOctober = ComponentLifecycle.openEndedFrom(LocalDate.of(2026, 10, 1));

            // When / Then
            assertThat(fromOctober.isLiveIn(new TaxYearId(2026))).isTrue();
            assertThat(fromOctober.isLiveIn(new TaxYearId(2025))).isFalse();
        }

        @Test
        void isLiveIn_whenWithdrawnInsideTheYear_isLiveThatYearAndNotAfter() {
            // Given — withdrawn on 30 September 2026
            ComponentLifecycle withdrawn = new ComponentLifecycle(
                    DateRange.between(LocalDate.of(2020, 4, 1), LocalDate.of(2026, 9, 30)));

            // When / Then
            assertThat(withdrawn.isLiveIn(new TaxYearId(2026))).isTrue();
            assertThat(withdrawn.isLiveIn(new TaxYearId(2027))).isFalse();
        }

        @Test
        void lifecycle_whenValidityIsNull_isRejected() {
            // Given / When / Then
            assertThatThrownBy(() -> new ComponentLifecycle(null))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("validity");
        }
    }

    @Nested
    @DisplayName("D-CASHFLAG — H-15 and O-13")
    class CashFlag {

        @Test
        void onlyCashCountsTowardTakeHome() {
            assertThat(hra().cashNature()).isEqualTo(CashNature.CASH);
        }

        @Test
        void aPerquisiteNeverReachesTakeHome() {
            // The reported bug: take-home included the annualised value of a car and its driver
            ComponentDefinition car = new ComponentDefinition(
                    new ComponentCode("PERQ_MOTOR_CAR"),
                    "Motor car",
                    Optional.of(HeadCode.SALARIES),
                    ComponentKind.PERQUISITE,
                    CashNature.NON_CASH,
                    Set.of(new RuleId("PERQ-CAR-2026")),
                    Set.of(),
                    false,
                    ComponentLifecycle.openEndedFrom(LocalDate.of(2026, 4, 1)),
                    provenance(), Liquidity.NONE);

            assertThat(car.cashNature()).isEqualTo(CashNature.NON_CASH);
        }

        @Test
        void cashOutflowIsNeitherIncomeNorTakeHome() {
            // EMPLOYEE_PF reduces cash but is not salary income, so it cannot be either of the others
            ComponentDefinition employeePf = new ComponentDefinition(
                    new ComponentCode("EMPLOYEE_PF"),
                    "Employee provident fund contribution",
                    Optional.of(HeadCode.SALARIES),
                    ComponentKind.EMPLOYEE_CONTRIBUTION,
                    CashNature.CASH_OUTFLOW,
                    Set.of(new RuleId("DED-80C-001")),
                    Set.of(),
                    false,
                    ComponentLifecycle.openEndedFrom(LocalDate.of(2026, 4, 1)),
                    provenance(), Liquidity.NONE);

            assertThat(employeePf.cashNature()).isEqualTo(CashNature.CASH_OUTFLOW);
        }
    }

    @Nested
    @DisplayName("head — a qualifying payment is income under no head (D-130)")
    class Head {

        private ComponentDefinition tuitionFees(Optional<HeadCode> head, ComponentKind kind) {
            return new ComponentDefinition(new ComponentCode("TUITION_FEES"), "Tuition fees", head, kind,
                    CashNature.CASH_OUTFLOW, Set.of(new RuleId("DED-SCHEDULE-XV")),
                    Set.of(), false, ComponentLifecycle.openEndedFrom(LocalDate.of(2026, 4, 1)), provenance(), Liquidity.NONE);
        }

        @Test
        void componentDefinition_whenAQualifyingPaymentHasNoHead_isAccepted() {
            // When
            ComponentDefinition fees = tuitionFees(Optional.empty(), ComponentKind.QUALIFYING_PAYMENT);

            // Then
            assertThat(fees.head()).isEmpty();
        }

        @Test
        void componentDefinition_whenAQualifyingPaymentNamesAHead_isRejected() {
            // When / Then
            assertThatThrownBy(() -> tuitionFees(Optional.of(HeadCode.SALARIES), ComponentKind.QUALIFYING_PAYMENT))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("income under no head");
        }

        @Test
        void componentDefinition_whenPayHasNoHead_isRejected() {
            // When / Then — only a qualifying payment may leave the partition
            assertThatThrownBy(() -> tuitionFees(Optional.empty(), ComponentKind.SALARY))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("every other kind belongs to one");
        }
    }

    @Nested
    @DisplayName("reachability — invariant I3 extended")
    class Reachability {

        @Test
        void aComponentThatFeedsNoRuleIsRejected() {
            // A well-spelled code nobody consumes is a figure the user enters and the
            // computation ignores — the bug an enum could never have caught
            assertThatThrownBy(() ->
                            hra(ComponentLifecycle.openEndedFrom(LocalDate.of(2026, 4, 1)), Set.of(), false))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("informationalOnly");
        }

        @Test
        void aComponentMarkedInformationalOnlyMayFeedNothing() {
            ComponentDefinition informational =
                    hra(ComponentLifecycle.openEndedFrom(LocalDate.of(2026, 4, 1)), Set.of(), true);

            assertThat(informational.feedsInto()).isEmpty();
            assertThat(informational.informationalOnly()).isTrue();
        }

        @Test
        void everyAttributeMustBeDeclared() {
            // Each is read rather than branched on, so none may be absent
            assertThatThrownBy(() ->
                            new ComponentDefinition(
                                    HRA, "House rent allowance", Optional.of(HeadCode.SALARIES), ComponentKind.SALARY,
                                    null, Set.of(SAL_HRA_001), Set.of(), false,
                                    ComponentLifecycle.openEndedFrom(LocalDate.of(2026, 4, 1)), provenance(), Liquidity.NONE))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("branched on");
        }

        @Test
        void salaryBaseForIsCarried() {
            // SAL-HRA-004's "basic + DA where the terms provide" is a set of components,
            // and W-062 has nowhere else to read it from
            assertThat(hra().salaryBaseFor()).containsExactly(new SalaryBaseInclusion(SAL_HRA_004, false));
        }
    }
}
