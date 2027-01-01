package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ItrFormChoice;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.portfolio.GiftedSaleIncome;
import com.thiru.wealthlens.tax.planning.profile.FamilyMember;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The chosen form with names from this draft's profile and the entries still to supply by hand. */
public record DraftItrForm(String taxYear, String regime, String returnKind, Optional<String> form,
        List<String> furnishing, List<ItrFormChoice.Verdict> verdicts, Optional<String> message, List<ItrFormChoice.Cell> cells,
        List<PersonIncome> incomeOfOthers, List<String> notFilled) {

    /** One entry beside the corresponding Schedule SPI amount, in the order entered. */
    public record PersonIncome(IncomeOfAnother.Relation relation, Optional<String> childMemberId, String head,
            Money amount, Optional<String> name) {
    }

    static DraftItrForm of(ItrFormChoice choice, List<FamilyMember> family, Optional<String> holderId, List<GiftedSaleIncome> sales) {
        List<String> missing = new ArrayList<>();
        List<PersonIncome> rows = new ArrayList<>();
        for (ItrFormChoice.IncludedIncome entry : choice.incomeOfOthers()) {
            Optional<String> name = nameOf(entry, family);
            rows.add(new PersonIncome(entry.relation(), entry.childMemberId(), entry.head(), entry.amount(), name));
            if (name.isEmpty()) {
                missing.add("Enter the name of the person who received the income in row " + rows.size() + ".");
            }
        }
        long count = sales.stream().filter(GiftedSaleIncome::isCountedForGiver)
                .filter(sale -> holderId.filter(sale.giverHolderId()::equals).isPresent()).count();
        if (!rows.isEmpty() && choice.form().isPresent() && choice.cells().stream().noneMatch(cell -> cell.schedule().equals("SPI"))) {
            missing.add("The app has no list of other people's income for this form. The total already includes this income.");
        }
        if (count > 0) {
            missing.add("The list leaves out " + count + (count == 1 ? " sale" : " sales")
                    + " of shares you gave away. The gain or loss counts as yours. If the form has a Schedule SPI, add it there.");
        }
        return new DraftItrForm(choice.taxYear(), choice.regime(), choice.returnKind(), choice.form(), choice.furnishing(),
                choice.verdicts(), choice.message(), choice.cells(), List.copyOf(rows), List.copyOf(missing));
    }

    private static Optional<String> nameOf(ItrFormChoice.IncludedIncome entry, List<FamilyMember> family) {
        return switch (entry.relation()) {
            case MINOR_CHILD -> family.stream().filter(member -> member.getRelationship() == FamilySnapshot.Relationship.CHILD
                    && entry.childMemberId().filter(member.getId()::equals).isPresent()).findFirst().map(FamilyMember::getName);
            case SPOUSE -> {
                List<FamilyMember> spouses = family.stream()
                        .filter(member -> member.getRelationship() == FamilySnapshot.Relationship.SPOUSE).toList();
                yield spouses.size() == 1 ? Optional.of(spouses.getFirst().getName()) : Optional.empty();
            }
            case SONS_WIFE -> Optional.empty();
        };
    }
}
