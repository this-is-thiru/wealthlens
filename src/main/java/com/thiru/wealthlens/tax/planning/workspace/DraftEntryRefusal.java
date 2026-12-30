package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Why a draft did not take an entry, and which one, as facts beside the sentence (W-864 to W-866). The sentence is logged, so
 * an amount stands only here ({@code DR 14} O1.1).
 *
 * @param at the path of the entry or its field in the draft's inputs, as a patch names it
 * @param firstDay the first day the field may hold, where a day is the problem and one bounds it
 * @param lastDay the last such day; both days are empty where no day fits
 * @param mostMonths the most months that can be proved, where months are the problem
 * @param mostAmount the most that can be proved, where an amount is
 */
public record DraftEntryRefusal(Reason reason, String at, Optional<LocalDate> firstDay, Optional<LocalDate> lastDay,
        Optional<Long> mostMonths, Optional<Money> mostAmount) implements RefusalFacts {

    /** What is wrong with the entry. */
    public enum Reason {
        FIELD_NOT_KNOWN,
        /** A value of another kind than its field's, such as a word for an amount. */
        VALUE_NOT_READ,
        /** A check of the entry's own, not named further. */
        ENTRY_BREAKS_A_RULE,
        VALUE_MISSING,
        NEGATIVE,
        LEFT_BEFORE_JOINED,
        DAY_OUTSIDE_TAX_YEAR,
        DAY_OUTSIDE_EMPLOYMENT,
        /** A second payslip in one month, or payslips out of order. */
        PAYSLIP_NOT_IN_A_LATER_MONTH,
        /** Told to the employer on the same day as the entry before it, or earlier. */
        DAY_NOT_AFTER_THE_LAST,
        EMPLOYMENT_NAMED_TWICE,
        /** A tax amount told without its kind, or its kind without an amount. */
        CREDIT_DOES_NOT_MATCH_ITS_KIND,
        NO_OTHER_EMPLOYMENT,
        /** It names something the draft does not hold. */
        NOT_ENTERED,
        /** It names a family member the taxpayer does not have. */
        NOT_IN_PROFILE,
        /** It names an entry by its place in a list, not by its id. */
        NAMED_BY_PLACE,
        ID_REPEATED,
        NAME_NOT_SHORT_TEXT,
        /** The proof list is neither empty nor as long as the entries it is for. */
        PROOF_NOT_MATCHED,
        PROOF_BEYOND_CLAIM
    }

    static ExplainedRefusalException of(Reason reason, String at, String message) {
        return new ExplainedRefusalException(message, at(reason, at));
    }

    /** A day that does not fit, and the days that would. */
    static ExplainedRefusalException ofDay(Reason reason, String at, LocalDate first, Optional<LocalDate> last, String message) {
        boolean noneFits = last.filter(first::isAfter).isPresent();
        return new ExplainedRefusalException(message, new DraftEntryRefusal(reason, at, noneFits ? Optional.empty() : Optional.of(first),
                noneFits ? Optional.empty() : last, Optional.empty(), Optional.empty()));
    }

    static ExplainedRefusalException ofMonths(Reason reason, String at, long most, String message) {
        return new ExplainedRefusalException(message, new DraftEntryRefusal(reason, at, Optional.empty(), Optional.empty(),
                Optional.of(most), Optional.empty()));
    }

    static ExplainedRefusalException ofAmount(Reason reason, String at, Money most, String message) {
        return new ExplainedRefusalException(message, new DraftEntryRefusal(reason, at, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(most)));
    }

    static DraftEntryRefusal at(Reason reason, String at) {
        return new DraftEntryRefusal(reason, at, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }
}
