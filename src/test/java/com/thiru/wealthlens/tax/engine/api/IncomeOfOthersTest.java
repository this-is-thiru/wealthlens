package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot.Relationship;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother.Relation;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.rules.condition.DisabilitySeverity;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.Fixtures;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class IncomeOfOthersTest {
    private static final TaxCalculator CALCULATOR = new TaxCalculator(
            new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2026)))));
    private static final RegimeCode OLD = new RegimeCode("FIRST_SCHEDULE_RATES");
    private static final Optional<LocalDate> GIVEN = Optional.of(LocalDate.of(2025, 6, 1));

    private static FamilySnapshot.Member member(String id, Relationship relationship, Optional<DisabilitySeverity> disability) {
        return new FamilySnapshot.Member(id, relationship, LocalDate.of(2015, 3, 1), true, disability,
                Optional.empty(), false, true);
    }

    private static EngineInputs parent() {
        return parent("2400000");
    }

    private static EngineInputs parent(String salary) {
        EngineInputs paid = Fixtures.salaried(salary, "0", List.of(), Optional.empty());
        FamilySnapshot family = new FamilySnapshot(List.of(member("one", Relationship.CHILD, Optional.empty()),
                member("two", Relationship.CHILD, Optional.empty()), member("relative", Relationship.SIBLING, Optional.empty()),
                member("three", Relationship.CHILD, Optional.of(DisabilitySeverity.DISABILITY))));
        return new EngineInputs(paid.taxYear(), paid.regime(), paid.temporal(), paid.entered(), paid.assessee(), family,
                paid.ledgers(), paid.elections(), paid.capitalGains(), paid.filing());
    }

    private static OtherSourceItem interest(String amount) {
        return new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of(amount), Money.ZERO, Money.ZERO, Money.ZERO,
                false, Optional.empty(), Money.ZERO);
    }

    private static IncomeOfAnother child(String id, String amount) {
        return new IncomeOfAnother(Relation.MINOR_CHILD, Optional.empty(), Optional.of(id), interest(amount));
    }

    @Test
    void compute_whenSpouseEarnsInterestOnGiftedMoney_includesItInFull() {
        // Given
        IncomeOfAnother spouse = new IncomeOfAnother(Relation.SPOUSE, GIVEN, Optional.empty(), interest("100000"));

        // When
        ComputedTax tax = CALCULATOR.compute(parent().withIncomeOfOthers(List.of(spouse)));

        // Then — 2,92,500 + (75,000 × 25% + 25,000 × 30%) × 1.04
        assertThat(tax.figures().bill()).isEqualTo(Money.of("319800"));
        assertThat(tax.workings().trace()).anySatisfy(step -> {
            assertThat(step.limitedBy()).contains("SPOUSE");
            assertThat(step.out()).contains(Money.of("100000"));
        });
    }

    @Test
    void compute_whenNewRegimeIncludesChildInterest_exemptsNothing() {
        // Given
        EngineInputs paid = parent();

        // When
        ComputedTax tax = CALCULATOR.compute(paid.withIncomeOfOthers(List.of(child("one", "60000"))));

        // Then — 2,92,500 + 60,000 × 25% × 1.04
        assertThat(CALCULATOR.compute(paid).figures().bill()).isEqualTo(Money.of("292500"));
        assertThat(tax.figures().bill()).isEqualTo(Money.of("308100"));
        assertThat(tax.workings().trace()).noneMatch(step -> step.rule().equals("OS-MINOR-CHILD-EXEMPT"));
    }

    @ParameterizedTest
    @CsvSource({"60000,1500,18252", "1000,1000,0"})
    void compute_whenOldRegimeIncludesOneChild_capsExemptionAtIncome(String amount, String exempt, String extra) {
        // Given
        EngineInputs paid = parent().under(OLD);

        // When
        ComputedTax tax = CALCULATOR.compute(paid.withIncomeOfOthers(List.of(child("one", amount))));

        // Then — 58,500 × 30% × 1.04, or nil when the whole receipt is exempt
        assertThat(tax.figures().bill().minus(CALCULATOR.compute(paid).figures().bill())).isEqualTo(Money.of(extra));
        assertThat(tax.workings().trace()).anySatisfy(step -> {
            assertThat(step.limitedBy()).contains("minor child one");
            assertThat(step.out()).contains(Money.of(amount));
        });
        assertThat(tax.workings().trace()).filteredOn(step -> step.rule().equals("OS-MINOR-CHILD-EXEMPT"))
                .singleElement().satisfies(step -> assertThat(step.out()).contains(Money.of(exempt)));
    }

    @Test
    void compute_whenTwoChildrenReceiveInterest_allowsOneExemptionEach() {
        // Given
        EngineInputs paid = parent().under(OLD);

        // When
        ComputedTax tax = CALCULATOR.compute(paid.withIncomeOfOthers(List.of(child("one", "30000"), child("two", "30000"))));

        // Then — (60,000 − 2 × 1,500) × 30% × 1.04
        assertThat(tax.figures().bill().minus(CALCULATOR.compute(paid).figures().bill())).isEqualTo(Money.of("17784"));
    }

    @Test
    void compute_whenChildReceivesSavingsInterest_deductsOnlyTheTaxableBalance() {
        // Given
        OtherSourceItem savings = new OtherSourceItem(OtherSourceKind.SAVINGS_DEPOSIT_INTEREST, Money.of("8000"),
                Money.ZERO, Money.ZERO, Money.ZERO, false, Optional.empty(), Money.ZERO);
        IncomeOfAnother entry = new IncomeOfAnother(Relation.MINOR_CHILD, Optional.empty(), Optional.of("one"), savings);

        // When
        ComputedTax tax = CALCULATOR.compute(parent().under(OLD).withIncomeOfOthers(List.of(entry)));

        // Then — 8,000 − 1,500
        assertThat(tax.figures().chapterEight()).isEqualTo(Money.of("6500"));
    }

    @Test
    void compute_whenChildReceivesDividend_limitsSurchargeOnlyOnTheTaxableDividend() {
        // Given — 4,90,50,000 less 50,000 plus 10,01,500 less 1,500 gives T2-4's 5,00,00,000
        OtherSourceItem dividend = new OtherSourceItem(OtherSourceKind.DIVIDEND, Money.of("1001500"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2026, 9, 5)), Money.ZERO);
        IncomeOfAnother entry = new IncomeOfAnother(Relation.MINOR_CHILD, Optional.empty(), Optional.of("one"), dividend);

        // When
        ComputedTax tax = CALCULATOR.compute(parent("49050000").under(OLD).withIncomeOfOthers(List.of(entry)));

        // Then — 1,48,12,500 × 10,00,000 / 5,00,00,000 = 2,96,250, charged at 15%
        assertThat(tax.workings().trace()).filteredOn(step -> step.rule().equals("RATE-SUR-FIRST-SCHEDULE-LIMIT"))
                .singleElement().satisfies(step -> {
                    assertThat(step.in()).contains(Money.of("296250"));
                    assertThat(step.out()).contains(Money.of("44437.50"));
                });
    }

    @Test
    void construct_whenGiftDateOrChildIsInconsistent_refusesTheEntry() {
        // Given
        OtherSourceItem item = interest("1000");
        Optional<String> id = Optional.of("one");

        // When / Then
        for (Relation gift : List.of(Relation.SPOUSE, Relation.SONS_WIFE)) {
            assertThatThrownBy(() -> new IncomeOfAnother(gift, Optional.empty(), Optional.empty(), item))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("gift date");
            assertThatThrownBy(() -> new IncomeOfAnother(gift, GIVEN, id, item))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("leave the child empty");
        }
        assertThatThrownBy(() -> new IncomeOfAnother(Relation.MINOR_CHILD, Optional.empty(), Optional.empty(), item))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("select the child");
        assertThatThrownBy(() -> new IncomeOfAnother(Relation.MINOR_CHILD, GIVEN, id, item))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("leave the gift date empty");
    }

    @Test
    void compute_whenGiftPredatesTheRuleOrChildIsExcluded_refusesTheIncome() {
        // Given
        IncomeOfAnother early = new IncomeOfAnother(Relation.SONS_WIFE, Optional.of(LocalDate.of(1973, 5, 31)),
                Optional.empty(), interest("1000"));
        EngineInputs paid = parent();

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.compute(paid.withIncomeOfOthers(List.of(early))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("on that date");
        for (String id : List.of("missing", "relative")) {
            assertThatThrownBy(() -> CALCULATOR.compute(paid.withIncomeOfOthers(List.of(child(id, "1000")))))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Select a child");
        }
        assertThatThrownBy(() -> CALCULATOR.compute(paid.withIncomeOfOthers(List.of(child("three", "1000")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("recorded disability");
    }
}
