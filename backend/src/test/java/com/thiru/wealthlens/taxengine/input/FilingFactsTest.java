package com.thiru.wealthlens.taxengine.input;

import static com.thiru.wealthlens.taxengine.input.InputRefusals.refusal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What {@link FilingFacts} refuses, one bad field at a time; each message is the record's own (W-240b). */
class FilingFactsTest {

    private static final LocalDate DUE = LocalDate.of(2027, 7, 31);

    @Test
    void construct_whenEveryFieldIsValid_isAccepted() {
        // When
        FilingFacts valid = new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, List.of(), Map.of(), Optional.empty());

        // Then
        assertThat(valid.dueDate()).isEqualTo(DUE);
    }

    static Stream<Arguments> refusals() {
        return Stream.of(
                refusal("payment amount null", () -> new FilingFacts.Payment(DUE, null),
                        "The payment of 2027-07-31 needs an amount above nil"),
                refusal("payment amount negative", () -> new FilingFacts.Payment(DUE, Money.of("-10000")),
                        "The payment of 2027-07-31 needs an amount above nil"),
                refusal("payment amount zero", () -> new FilingFacts.Payment(DUE, Money.ZERO),
                        "The payment of 2027-07-31 needs an amount above nil"),
                refusal("dueDate null", () -> new FilingFacts(null, Optional.empty(), List.of(), Money.ZERO, List.of(), Map.of(), Optional.empty()),
                        "FilingFacts must carry a due date"),
                refusal("advanceTaxPaid null", () -> new FilingFacts(DUE, Optional.empty(), null, Money.ZERO, List.of(), Map.of(), Optional.empty()),
                        "FilingFacts.advanceTaxPaid may not be null"),
                refusal("taxAtSource null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), null, List.of(), Map.of(), Optional.empty()),
                        "FilingFacts.taxAtSource must be nil or more"),
                refusal("taxAtSource negative", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.of("-1"), List.of(), Map.of(), Optional.empty()),
                        "FilingFacts.taxAtSource must be nil or more"),
                refusal("selfAssessmentPaid null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, null, Map.of(), Optional.empty()),
                        "FilingFacts.selfAssessmentPaid may not be null"),
                refusal("declarations null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, List.of(), null, Optional.empty()),
                        "FilingFacts.declarations may not be null"),
                refusal("refundGrantedOn null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, List.of(), Map.of(), null),
                        "FilingFacts.refundGrantedOn may not be null"),
                refusal("declared amount negative", () -> new Declaration.Amount(Money.of("-1")),
                        "A declared amount must be nil or more"),
                refusal("declared amount null", () -> new Declaration.Amount(null),
                        "A declared amount must be nil or more"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusals")
    void construct_whenOneFieldIsBad_isRefusedNamingIt(String badField, ThrowingCallable construct, String message) {
        // When / Then
        assertThatThrownBy(construct).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }
}
