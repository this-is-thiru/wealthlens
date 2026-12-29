package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.api.PayChangeRefusal.Reason;
import com.thiru.wealthlens.tax.engine.input.EmployerFund;
import com.thiru.wealthlens.tax.engine.rules.generated.ComponentCodes;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AllocationSpaceTest {

    @Test
    void new_whenNothingIsMovable_isRefused() {
        assertThatThrownBy(() -> new AllocationSpace(NodeHarness.plainTaxpayer(), new AllocationSpace.Moves(Set.of(), Set.of(), Set.of()),
                ComponentCodes.SPECIAL_ALLOWANCE, Money.ZERO, 6, ProvidentFundTerms.FOLLOW_BASIC)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one component");
    }

    @Test
    void new_whenTheResidualIsAlsoMovable_isRefused() {
        assertThatThrownBy(() -> new AllocationSpace(NodeHarness.plainTaxpayer(), new AllocationSpace.Moves(Set.of(ComponentCodes.SPECIAL_ALLOWANCE), Set.of(), Set.of()),
                ComponentCodes.SPECIAL_ALLOWANCE, Money.ZERO, 6, ProvidentFundTerms.FOLLOW_BASIC)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot also be one of them");
    }

    @Test
    void new_whenTheFloorIsNegative_isRefused() {
        assertThatThrownBy(() -> new AllocationSpace(NodeHarness.plainTaxpayer(), new AllocationSpace.Moves(Set.of(ComponentCodes.HRA), Set.of(), Set.of()),
                ComponentCodes.SPECIAL_ALLOWANCE, Money.of("-1"), 6, ProvidentFundTerms.FOLLOW_BASIC)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be negative");
    }

    @Test
    void new_whenTheBreadthIsNil_isRefused() {
        assertThatThrownBy(() -> new AllocationSpace(NodeHarness.plainTaxpayer(), new AllocationSpace.Moves(Set.of(ComponentCodes.HRA), Set.of(), Set.of()),
                ComponentCodes.SPECIAL_ALLOWANCE, Money.ZERO, 0, ProvidentFundTerms.FOLLOW_BASIC)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one component, not 0");
    }

    @Test
    void new_whenAPartIsMissing_isRefused() {
        assertThatThrownBy(() -> new AllocationSpace(null, new AllocationSpace.Moves(Set.of(ComponentCodes.HRA), Set.of(), Set.of()), ComponentCodes.SPECIAL_ALLOWANCE,
                Money.ZERO, 6, ProvidentFundTerms.FOLLOW_BASIC)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("needs the inputs");
    }

    @Test
    void constructor_whenTheProvidentFundIsMovable_isRefusedNamingBasic() {
        // Given / When / Then — employer PF follows basic (A2.2 C8)
        assertThatThrownBy(() -> new AllocationSpace(NodeHarness.plainTaxpayer(), new AllocationSpace.Moves(Set.of(), Set.of(EmployerFund.RECOGNISED_PROVIDENT_FUND), Set.of()), ComponentCodes.SPECIAL_ALLOWANCE, Money.ZERO, 6, ProvidentFundTerms.FOLLOW_BASIC))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("follows basic pay")
                .hasMessageContaining("name BASIC movable");
    }

    @Test
    void constructor_whenOnlyAFundIsMovable_isAccepted() {
        // Given / When
        AllocationSpace space = new AllocationSpace(NodeHarness.plainTaxpayer(), new AllocationSpace.Moves(Set.of(), Set.of(EmployerFund.NOTIFIED_PENSION_SCHEME), Set.of()), ComponentCodes.SPECIAL_ALLOWANCE, Money.ZERO, 6, ProvidentFundTerms.FOLLOW_BASIC);

        // Then
        assertThat(space.moves().movableFunds()).containsExactly(EmployerFund.NOTIFIED_PENSION_SCHEME);
    }

    @Test
    void new_whenTheProvidentFundTermsAreMissing_isRefused() {
        assertThatThrownBy(() -> new AllocationSpace(NodeHarness.plainTaxpayer(), new AllocationSpace.Moves(Set.of(ComponentCodes.HRA), Set.of(), Set.of()),
                ComponentCodes.SPECIAL_ALLOWANCE, Money.ZERO, 6, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("provident fund terms");
    }

    @Test
    void providentFundTerms_whenTheBaseIsNull_isRefused() {
        assertThatThrownBy(() -> new ProvidentFundTerms(true, true, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Optional.empty()");
    }

    @Test
    void constructor_whenTheRequestDoesNotFit_givesTheReasonAsACode() {
        // Given
        AllocationSpace.Moves hra = new AllocationSpace.Moves(Set.of(ComponentCodes.HRA), Set.of(), Set.of());
        AllocationSpace.Moves fund = new AllocationSpace.Moves(Set.of(), Set.of(EmployerFund.RECOGNISED_PROVIDENT_FUND), Set.of());

        // When / Then
        assertThat(RefusalFacts.of(() -> new AllocationSpace.Moves(Set.of(), Set.of(), Set.of())))
                .isEqualTo(new PayChangeRefusal(Reason.NOTHING_MAY_MOVE, Optional.empty(), Optional.empty()));
        assertThat(refusal(hra, ComponentCodes.HRA, "0", 6))
                .isEqualTo(new PayChangeRefusal(Reason.FUNDS_THE_MOVES, Optional.of("HRA"), Optional.empty()));
        assertThat(refusal(fund, ComponentCodes.SPECIAL_ALLOWANCE, "0", 6))
                .isEqualTo(new PayChangeRefusal(Reason.FOLLOWS_BASIC_PAY, Optional.of("RECOGNISED_PROVIDENT_FUND"), Optional.empty()));
        assertThat(refusal(hra, ComponentCodes.SPECIAL_ALLOWANCE, "-1", 6))
                .isEqualTo(new PayChangeRefusal(Reason.CASH_FLOOR_NOT_AN_AMOUNT, Optional.empty(), Optional.empty()));
        assertThat(refusal(hra, ComponentCodes.SPECIAL_ALLOWANCE, "0", 0))
                .isEqualTo(new PayChangeRefusal(Reason.CHECK_BREADTH_OUT_OF_RANGE, Optional.empty(), Optional.empty()));
    }

    private static Object refusal(AllocationSpace.Moves moves, ComponentCode residual, String floor, int breadth) {
        return RefusalFacts.of(() -> new AllocationSpace(NodeHarness.plainTaxpayer(), moves, residual, Money.of(floor), breadth,
                ProvidentFundTerms.FOLLOW_BASIC));
    }

    @Test
    void moves_whenASetIsNull_isRefused() {
        // Given / When / Then
        assertThatThrownBy(() -> new AllocationSpace.Moves(Set.of(ComponentCodes.HRA), Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("an empty set where none may move");
    }

    @Test
    void moves_whenOnlyAContributionIsNamed_isAccepted() {
        // Given / When
        AllocationSpace.Moves moves = new AllocationSpace.Moves(Set.of(), Set.of(), Set.of(ComponentCodes.EMPLOYEE_NPS));

        // Then
        assertThat(moves.contributions()).containsExactly(ComponentCodes.EMPLOYEE_NPS);
    }
}
