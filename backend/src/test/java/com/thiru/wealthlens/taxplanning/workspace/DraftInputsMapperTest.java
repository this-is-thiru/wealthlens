package com.thiru.wealthlens.taxplanning.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxengine.input.LumpSumReceipt;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/** Reading drafts stored before a field of the entered facts existed (W-089a, W-089a1). */
class DraftInputsMapperTest {

    @Test
    void read_whenADraftWasStoredBeforeSharesOfAdditionalSalary_holdsNone() {
        // Given
        String stored = storedWithoutShares();

        // When
        DraftInputs read = DraftInputsMapper.read(stored);

        // Then
        assertThat(read.entered().additionalSalaryShares()).isEmpty();
    }

    @Test
    void tree_whenADraftWasStoredBeforeSharesOfAdditionalSalary_holdsAnEmptyListToPatch() {
        // Given
        String stored = storedWithoutShares();

        // When
        ObjectNode tree = (ObjectNode) DraftInputsMapper.tree(stored);

        // Then
        assertThat(tree.get("entered").get("additionalSalaryShares").isArray()).isTrue();
        assertThat(tree.get("entered").get("additionalSalaryShares").isEmpty()).isTrue();
    }

    @Test
    void read_whenADraftWasStoredBeforeLumpSumReceipts_holdsNone() {
        // Given
        String stored = storedWithout("lumpSumReceipts");

        // When
        DraftInputs read = DraftInputsMapper.read(stored);

        // Then
        assertThat(read.entered().lumpSumReceipts()).isEmpty();
    }

    @Test
    void read_whenADraftHoldsALumpSumReceipt_readsItsFacts() {
        // Given
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).set("lumpSumReceipts", DraftInputsMapper.MAPPER.readTree("""
                [{"nature": "TERMINATION_COMPENSATION", "amount": {"amountInRupees": 900000}, "serviceYears": 5,
                  "unexpiredTermYears": 4, "voluntaryRetirementDeductionClaimed": false,
                  "earlierYears": [{"year": {"startYear": 2025}, "totalIncome": {"amountInRupees": 2000000},
                                    "taxOnEnhancedTotalIncome": {"amountInRupees": 300000}}]}]"""));

        // When
        LumpSumReceipt receipt = DraftInputsMapper.read(DraftInputsMapper.text(tree)).entered().lumpSumReceipts().getFirst();

        // Then
        assertThat(receipt.nature()).isEqualTo(LumpSumReceipt.Nature.TERMINATION_COMPENSATION);
        assertThat(receipt.amount()).isEqualTo(Money.of("900000"));
        assertThat(receipt.serviceYears()).contains(5);
        assertThat(receipt.unexpiredTermYears()).contains(4);
        assertThat(receipt.earlierYears()).singleElement()
                .satisfies(year -> assertThat(year.year()).isEqualTo(TaxYearId.of(2025)));
    }

    private static String storedWithoutShares() {
        return storedWithout("additionalSalaryShares");
    }

    private static String storedWithout(String list) {
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).remove(list);
        return DraftInputsMapper.text(tree);
    }
}
