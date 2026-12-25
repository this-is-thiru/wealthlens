package com.thiru.wealthlens.tax.engine.pipeline;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Term;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BucketOutcomeTest {

    private static final BucketFacts FACTS = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
            LocalDate.of(2024, 4, 1), LocalDate.of(2026, 9, 1), SideVenue.UNRECORDED, SideVenue.UNRECORDED, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");

    private static final BucketOutcome.SaleValue FETCHED = new BucketOutcome.SaleValue(Money.ZERO, Optional.empty());

    @Test
    void new_whenBothATermAndALeavingRowAreGiven_refuses() {
        // Given
        BucketOutcome.TermDecision decision = new BucketOutcome.TermDecision(Term.LONG_TERM, RuleIds.CG_TERM_LISTED_SECURITY, Optional.of(12));

        // When / Then
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.of(RuleIds.CG_DEPOSIT),
                Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Optional.empty(), FETCHED, Money.ZERO, Optional.empty(), Optional.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void new_whenNeitherIsGiven_refuses() {
        // When / Then
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.empty(), Optional.empty(), Money.ZERO,
                Money.ZERO, Money.ZERO, Money.ZERO, Optional.empty(), FETCHED, Money.ZERO, Optional.empty(), Optional.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void new_whenAFigureOrThePartIsMissing_refuses() {
        // Given
        BucketOutcome.TermDecision decision = new BucketOutcome.TermDecision(Term.LONG_TERM, RuleIds.CG_TERM_LISTED_SECURITY, Optional.of(12));
        String refusal = "A bucket's outcome states its consideration, costs and expenditure, its part or none, its sale value"
                + ", its exemption, its indexed measure or none and its gain before and once indexed or none";

        // When / Then
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.empty(),
                null, Money.ZERO, Money.ZERO, Money.ZERO, Optional.empty(), FETCHED, Money.ZERO, Optional.empty(), Optional.empty(),
                Optional.empty())).hasMessage(refusal);
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.empty(),
                Money.ZERO, null, Money.ZERO, Money.ZERO, Optional.empty(), FETCHED, Money.ZERO, Optional.empty(), Optional.empty(),
                Optional.empty())).hasMessage(refusal);
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.empty(),
                Money.ZERO, Money.ZERO, null, Money.ZERO, Optional.empty(), FETCHED, Money.ZERO, Optional.empty(), Optional.empty(),
                Optional.empty())).hasMessage(refusal);
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.empty(),
                Money.ZERO, Money.ZERO, Money.ZERO, null, Optional.empty(), FETCHED, Money.ZERO, Optional.empty(), Optional.empty(),
                Optional.empty())).hasMessage(refusal);
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.empty(),
                Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, null, FETCHED, Money.ZERO, Optional.empty(), Optional.empty(),
                Optional.empty())).hasMessage(refusal);
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.empty(),
                Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Optional.empty(), null, Money.ZERO, Optional.empty(), Optional.empty(),
                Optional.empty())).hasMessage(refusal);
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.empty(),
                Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Optional.empty(), FETCHED, null, Optional.empty(), Optional.empty(),
                Optional.empty())).hasMessage(refusal);
        assertThatThrownBy(() -> new BucketOutcome(FACTS, Money.ZERO, List.of(), Optional.of(decision), Optional.empty(),
                Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Optional.empty(), FETCHED, Money.ZERO, null, Optional.empty(), Optional.empty())).hasMessage(refusal);
        assertThatThrownBy(() -> new BucketOutcome.IndexedMeasure(Money.ZERO, Money.ZERO, null, Money.ZERO, Money.ZERO))
                .hasMessage("An indexed measure states both costs, the gain and both taxes");
        assertThatThrownBy(() -> new BucketOutcome.SaleValue(null, Optional.empty()))
                .hasMessage("A sale value states what was received, and the stamp duty value or none");
        assertThatThrownBy(() -> new BucketOutcome.SaleValue(Money.ZERO, null))
                .hasMessage("A sale value states what was received, and the stamp duty value or none");
    }
}
