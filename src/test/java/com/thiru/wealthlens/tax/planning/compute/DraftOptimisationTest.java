package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.api.Optimisation;
import com.thiru.wealthlens.tax.engine.api.Optimisation.Change;
import com.thiru.wealthlens.tax.engine.api.Optimisation.ComponentFacts;
import com.thiru.wealthlens.tax.engine.api.Optimisation.FollowingChange;
import com.thiru.wealthlens.tax.engine.api.Optimisation.FundChange;
import com.thiru.wealthlens.tax.engine.api.Optimisation.Liquidity;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.compute.DraftOptimisation.HrSupport;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Each move carries the table's value (W-238f C1a; W-238g C4a). */
class DraftOptimisationTest {

    private static final Liquidity NONE = new Liquidity(List.of(), List.of());

    private static final HrSupportTable TABLE = new HrSupportTable(Map.of(
            "HRA", HrSupportLikelihood.HIGH,
            "CONVEYANCE_ALLOWANCE", HrSupportLikelihood.MEDIUM,
            "NOTIFIED_PENSION_SCHEME", HrSupportLikelihood.EMPLOYER_DISCRETION,
            "RECOGNISED_PROVIDENT_FUND", HrSupportLikelihood.LOW));

    private static final Map<String, String> NAMES = Map.of("HRA", "House rent allowance", "CONVEYANCE_ALLOWANCE", "Conveyance",
            "NOTIFIED_PENSION_SCHEME", "NPS by the employer", "RECOGNISED_PROVIDENT_FUND", "Provident fund by the employer",
            "BASIC", "Basic salary", "EMPLOYEE_NPS", "Your own NPS", "BONUS", "Bonus");

    private static Change change(String component) {
        return new Change(component, new ComponentFacts("SALARY", "CASH", List.of(), NONE), Money.ZERO, Money.TEN,
                Optional.empty(), Money.ZERO);
    }

    @Test
    void of_whenComponentsFundsAFollowerAndAContributionMove_givesComponentsThenFundsAndNoneForTheOthers() {
        // Given — the provident fund only follows basic, and the employee's NPS is their own declaration (W-238k C5a);
        // the table holds no EMPLOYEE_NPS, so asking it would throw
        Optimisation optimisation = new Optimisation(new Optimisation.Bill("NEW_TAX_REGIME", Money.TEN),
                new Optimisation.Bill("NEW_TAX_REGIME", Money.ZERO), new Optimisation.Changes(
                List.of(change("HRA"), change("CONVEYANCE_ALLOWANCE")),
                List.of(new FundChange("NOTIFIED_PENSION_SCHEME", List.of(), Money.ZERO, Money.TEN, Optional.empty(),
                        Money.ZERO, NONE)),
                List.of(new FollowingChange("RECOGNISED_PROVIDENT_FUND", List.of(), Money.ZERO, Money.TEN, List.of("BASIC"),
                        NONE)),
                List.of(change("EMPLOYEE_NPS"))), Money.ZERO,
                new Optimisation.Search(List.of("HRA"), 1, Optional.empty(), Optional.empty()));

        // When
        DraftOptimisation view = DraftOptimisation.of(optimisation, TABLE, NAMES);

        // Then
        assertThat(view.optimisation()).isSameAs(optimisation);
        assertThat(view.hrSupport()).containsExactly(
                new HrSupport("HRA", HrSupportLikelihood.HIGH),
                new HrSupport("CONVEYANCE_ALLOWANCE", HrSupportLikelihood.MEDIUM),
                new HrSupport("NOTIFIED_PENSION_SCHEME", HrSupportLikelihood.EMPLOYER_DISCRETION));
        // W-818: every amount it changes and the one it follows, and no other
        assertThat(view.names()).containsOnlyKeys("HRA", "CONVEYANCE_ALLOWANCE", "NOTIFIED_PENSION_SCHEME", "RECOGNISED_PROVIDENT_FUND",
                "BASIC", "EMPLOYEE_NPS").containsEntry("HRA", "House rent allowance").containsEntry("BASIC", "Basic salary");
    }

    @Test
    void of_whenTheYearHasNoNameForAnAmount_failsNamingIt() {
        // Given
        Optimisation optimisation = new Optimisation(new Optimisation.Bill("NEW_TAX_REGIME", Money.TEN),
                new Optimisation.Bill("NEW_TAX_REGIME", Money.ZERO),
                new Optimisation.Changes(List.of(change("HRA")), List.of(), List.of(), List.of()), Money.ZERO,
                new Optimisation.Search(List.of(), 1, Optional.empty(), Optional.empty()));

        // When / Then
        assertThatThrownBy(() -> DraftOptimisation.of(optimisation, TABLE, Map.of())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HRA");
    }
}
