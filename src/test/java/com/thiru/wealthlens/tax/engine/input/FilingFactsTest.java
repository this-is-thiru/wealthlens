package com.thiru.wealthlens.tax.engine.input;

import static com.thiru.wealthlens.tax.engine.input.InputRefusals.refusal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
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
    private static final RegimeCode NEW = new RegimeCode("NEW_TAX_REGIME");

    @Test
    void construct_whenEveryFieldIsValid_isAccepted() {
        // When
        FilingFacts valid = new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, List.of(), Map.of(), Optional.empty(), Optional.empty());

        // Then
        assertThat(valid.dueDate()).isEqualTo(DUE);
    }

    /** Revised on the due day, the first return furnished on {@code first}. */
    private static FilingFacts revised(Optional<LocalDate> first) {
        return new FilingFacts(DUE, first, List.of(), Money.ZERO, List.of(), Map.of(), Optional.empty(),
                Optional.of(new FilingFacts.RevisedReturn(DUE, NEW)));
    }

    @Test
    void construct_whenRevisedOnTheDayItWasFurnished_isAccepted() {
        // When / Then — the same day is not before it
        assertThat(revised(Optional.of(DUE)).lateBecause(DUE.plusYears(1))).isEmpty();
    }

    static Stream<Arguments> refusals() {
        return Stream.of(
                refusal("payment amount null", () -> new FilingFacts.Payment(DUE, null),
                        "The payment of 2027-07-31 needs an amount above nil"),
                refusal("payment amount negative", () -> new FilingFacts.Payment(DUE, Money.of("-10000")),
                        "The payment of 2027-07-31 needs an amount above nil"),
                refusal("payment amount zero", () -> new FilingFacts.Payment(DUE, Money.ZERO),
                        "The payment of 2027-07-31 needs an amount above nil"),
                refusal("dueDate null", () -> new FilingFacts(null, Optional.empty(), List.of(), Money.ZERO, List.of(), Map.of(), Optional.empty(), Optional.empty()),
                        "FilingFacts must carry a due date"),
                refusal("advanceTaxPaid null", () -> new FilingFacts(DUE, Optional.empty(), null, Money.ZERO, List.of(), Map.of(), Optional.empty(), Optional.empty()),
                        "FilingFacts.advanceTaxPaid may not be null"),
                refusal("taxAtSource null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), null, List.of(), Map.of(), Optional.empty(), Optional.empty()),
                        "FilingFacts.taxAtSource must be nil or more"),
                refusal("taxAtSource negative", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.of("-1"), List.of(), Map.of(), Optional.empty(), Optional.empty()),
                        "FilingFacts.taxAtSource must be nil or more"),
                refusal("selfAssessmentPaid null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, null, Map.of(), Optional.empty(), Optional.empty()),
                        "FilingFacts.selfAssessmentPaid may not be null"),
                refusal("declarations null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, List.of(), null, Optional.empty(), Optional.empty()),
                        "FilingFacts.declarations may not be null"),
                refusal("refundGrantedOn null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, List.of(), Map.of(), null, Optional.empty()),
                        "FilingFacts.refundGrantedOn may not be null"),
                refusal("revisedReturn null", () -> new FilingFacts(DUE, Optional.empty(), List.of(), Money.ZERO, List.of(), Map.of(),
                        Optional.empty(), null), "FilingFacts.revisedReturn may not be null"),
                refusal("revised day null", () -> new FilingFacts.RevisedReturn(null, NEW), "A revised return needs the day"),
                refusal("first return's regime null", () -> new FilingFacts.RevisedReturn(DUE, null), "A revised return needs the day"),
                refusal("revised with no first return", () -> revised(Optional.empty()), "but was not given"),
                refusal("revised before the first return", () -> revised(Optional.of(DUE.plusDays(1))), "but was 2027-08-01"),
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
