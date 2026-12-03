package com.thiru.wealthlens.taxplanning.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/** Reading drafts stored before a field of the entered facts existed (W-089a). */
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

    private static String storedWithoutShares() {
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).remove("additionalSalaryShares");
        return DraftInputsMapper.text(tree);
    }
}
