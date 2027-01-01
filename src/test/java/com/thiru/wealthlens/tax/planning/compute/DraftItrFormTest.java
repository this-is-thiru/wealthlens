package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.ItrFormChoice;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot.Relationship;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother.Relation;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.portfolio.GiftedSaleIncome;
import com.thiru.wealthlens.tax.planning.profile.FamilyMember;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DraftItrFormTest {
    private static final ItrFormChoice.IncludedIncome CHILD = new ItrFormChoice.IncludedIncome(
            Relation.MINOR_CHILD, Optional.of("child"), "OTHER_SOURCES", Money.of("58500"));
    private static final ItrFormChoice.IncludedIncome SPOUSE = new ItrFormChoice.IncludedIncome(
            Relation.SPOUSE, Optional.empty(), "OTHER_SOURCES", Money.of("100000"));

    private static FamilyMember member(String id, String name, Relationship relationship) {
        FamilyMember member = new FamilyMember();
        member.setId(id);
        member.setName(name);
        member.setRelationship(relationship);
        return member;
    }

    private static ItrFormChoice choice(String form, ItrFormChoice.IncludedIncome... entries) {
        ItrFormChoice.Verdict verdict = new ItrFormChoice.Verdict(form, form, "ELIGIBLE", List.of(), Optional.empty(), List.of());
        ItrFormChoice.Cell cell = new ItrFormChoice.Cell("SPI", "SPI[1].amount", "SPI_AMOUNT", "Amount",
                Optional.of(CHILD.amount()), Optional.empty());
        return new ItrFormChoice("2025-26", "FIRST_SCHEDULE_RATES", "S139_1", Optional.of(form),
                List.of("DIGITAL_SIGNATURE"), List.of(verdict), Optional.empty(),
                form.equals("ITR-1") || entries.length == 0 ? List.of() : List.of(cell), List.of(entries));
    }

    @Test
    void of_whenRelativesReceiveIncome_preservesTheChoiceAndNamesKnownPeopleInOrder() {
        // Given
        ItrFormChoice choice = choice("ITR-2", CHILD, SPOUSE, new ItrFormChoice.IncludedIncome(
                Relation.SONS_WIFE, Optional.empty(), "OTHER_SOURCES", Money.of("5000")));
        List<FamilyMember> family = List.of(member("other", "Ravi", Relationship.SPOUSE), member("child", "Kiran", Relationship.CHILD));

        // When
        DraftItrForm form = DraftItrForm.of(choice, family, Optional.empty(), List.of());

        // Then
        assertThat(form.taxYear()).isEqualTo(choice.taxYear());
        assertThat(form.regime()).isEqualTo(choice.regime());
        assertThat(form.returnKind()).isEqualTo(choice.returnKind());
        assertThat(form.form()).isEqualTo(choice.form());
        assertThat(form.furnishing()).isEqualTo(choice.furnishing());
        assertThat(form.verdicts()).isEqualTo(choice.verdicts());
        assertThat(form.message()).isEqualTo(choice.message());
        assertThat(form.cells()).isEqualTo(choice.cells());
        assertThat(form.incomeOfOthers()).extracting(DraftItrForm.PersonIncome::name)
                .containsExactly(Optional.of("Kiran"), Optional.of("Ravi"), Optional.empty());
        assertThat(form.incomeOfOthers()).map(row -> new ItrFormChoice.IncludedIncome(row.relation(), row.childMemberId(),
                row.head(), row.amount())).isEqualTo(choice.incomeOfOthers());
        assertThat(form.notFilled()).containsExactly("Enter the name of the person who received the income in row 3.");
    }

    @Test
    void of_whenTheFormHasNoSpi_explainsThatTheTotalIncludesTheIncome() {
        // Given
        ItrFormChoice choice = choice("ITR-1", CHILD);

        // When
        DraftItrForm form = DraftItrForm.of(choice, List.of(member("child", "Kiran", Relationship.CHILD)), Optional.empty(), List.of());

        // Then
        assertThat(form.notFilled()).containsExactly(
                "The app has no list of other people's income for this form. The total already includes this income.");
    }

    @Test
    void of_whenTwoSpousesAreListed_leavesTheNameOpen() {
        // Given
        List<FamilyMember> family = List.of(member("a", "Asha", Relationship.SPOUSE), member("b", "Ravi", Relationship.SPOUSE));

        // When
        DraftItrForm form = DraftItrForm.of(choice("ITR-2", SPOUSE), family, Optional.empty(), List.of());

        // Then
        assertThat(form.incomeOfOthers().getFirst().name()).isEmpty();
        assertThat(form.notFilled()).hasSize(1);
    }

    private static GiftedSaleIncome sale(String giver, String countedFor) {
        return new GiftedSaleIncome("gift", giver, "receiver", Optional.empty(), LocalDate.of(2025, 6, 1),
                "sale", "ABC", "ABC", 1, LocalDate.of(2025, 9, 5), countedFor, "Sale of gifted shares");
    }

    @Test
    void of_whenGiftedSharesAreSold_countsOnlyThisGiversTaxableSales() {
        // Given
        ItrFormChoice choice = choice("ITR-2");
        Optional<String> holder = Optional.of("owner");
        GiftedSaleIncome receiver = sale("owner", "receiver");

        // When
        DraftItrForm form = DraftItrForm.of(choice, List.of(), holder,
                List.of(sale("owner", "owner"), receiver, sale("other", "other")));

        // Then
        assertThat(form.notFilled()).containsExactly(
                "The list leaves out 1 sale of shares you gave away. The gain or loss counts as yours. If the form has a Schedule SPI, add it there.");
        assertThat(DraftItrForm.of(choice, List.of(), holder, List.of(receiver)).notFilled()).isEmpty();
    }
}
