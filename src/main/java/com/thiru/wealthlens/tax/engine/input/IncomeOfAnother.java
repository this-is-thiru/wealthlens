package com.thiru.wealthlens.tax.engine.input;

import java.time.LocalDate;
import java.util.Optional;

/** Income entered once on the draft of the person taxed on it. The gift date fixes the relationship rule for a gift. */
public record IncomeOfAnother(Relation relation, Optional<LocalDate> givenOn, Optional<String> childMemberId, OtherSourceItem item) {

    /** Who received the income, relative to the taxpayer. */
    public enum Relation {
        SPOUSE, SONS_WIFE, MINOR_CHILD
    }

    public IncomeOfAnother {
        if (relation == null || item == null || givenOn == null || childMemberId == null) {
            throw new IllegalArgumentException("Give the relationship and income item, with a gift date or a child.");
        }
        if (relation == Relation.MINOR_CHILD) {
            if (childMemberId.filter(id -> !id.isBlank()).isEmpty() || givenOn.isPresent()) {
                throw new IllegalArgumentException("For a minor child's income, select the child and leave the gift date empty.");
            }
        } else if (givenOn.isEmpty() || childMemberId.isPresent()) {
            throw new IllegalArgumentException("For income from gifted money, give the gift date and leave the child empty.");
        }
    }

    IncomeOfAnother aYearOn() {
        return new IncomeOfAnother(relation, givenOn, childMemberId, item.aYearOn());
    }
}
