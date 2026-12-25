package com.thiru.wealthlens.tax.engine.rules.regime;

import static com.thiru.wealthlens.tax.engine.rules.RuleRefusals.refusal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What {@link DeadlineSpec.ReturnDueDate} (W-389b) refuses. */
class DeadlineSpecTest {

    @Test
    void construct_whenEveryFieldIsValid_isAccepted() {
        // When
        DeadlineSpec.ReturnDueDate valid = new DeadlineSpec.ReturnDueDate("s.263(1)", Optional.empty());

        // Then
        assertThat(valid.section()).isEqualTo("s.263(1)");
    }

    static Stream<Arguments> refusals() {
        return Stream.of(
                refusal("return's section null", () -> new DeadlineSpec.ReturnDueDate(null, Optional.empty()),
                        "ReturnDueDate must name the provision that fixes the return's due date"),
                refusal("return's section blank", () -> new DeadlineSpec.ReturnDueDate(" ", Optional.empty()),
                        "ReturnDueDate must name the provision that fixes the return's due date"),
                refusal("reading null", () -> new DeadlineSpec.ReturnDueDate("263(1)", null), "ReturnDueDate's reading"),
                refusal("reading blank", () -> new DeadlineSpec.ReturnDueDate("263(1)", Optional.of(" ")),
                        "ReturnDueDate's reading"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusals")
    void construct_whenOneFieldIsBad_isRefusedNamingIt(String badField, ThrowingCallable construct, String message) {
        // When / Then
        assertThatThrownBy(construct).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }
}
