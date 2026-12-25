package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.ReturnDueDates;
import com.thiru.wealthlens.tax.engine.rules.definition.ReturnDueDates.DatedKind;
import com.thiru.wealthlens.tax.engine.rules.definition.ReturnDueDates.Timing;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Whether a kind of return fits the day the inputs' return is furnished (W-629): a late one is another kind, under another
 * sub-section, than one furnished by the due date, a revised one is a third (W-631), and each has a last day of its own. The kinds,
 * their timing and that day are the year's data.
 */
final class ReturnKindTiming {

    private ReturnKindTiming() {
    }

    /**
     * Why no form is chosen for {@code kind}: it is the other timing's, its last day is past, or the year's rules name no form
     * for it. Empty where the due day does not decide the kind, such as an answer to a notice.
     */
    static Optional<String> refusal(ReturnDueDates dates, EngineInputs inputs, ReturnKind kind) {
        Optional<DatedKind> asked = dates.dated(kind);
        if (asked.isEmpty()) {
            return Optional.empty();
        }
        LocalDate due = inputs.filing().dueDate();
        Optional<String> late = inputs.filing().lateBecause(inputs.asOfDate());
        Timing first = late.isPresent() ? Timing.AFTER_THE_DUE_DATE : Timing.BY_THE_DUE_DATE;
        Timing actual = inputs.filing().revisedReturn().isPresent() ? Timing.IN_PLACE_OF_ANOTHER : first;
        if (asked.get().timing() == actual) {
            Optional<String> firstTooLate = dates.furnished(first).stream().flatMap(dated -> closed(dated, inputs).stream()).findFirst();
            return firstTooLate.or(() -> closed(asked.get(), inputs)).or(asked.get()::noFormBecause);
        }
        if (asked.get().timing() == Timing.IN_PLACE_OF_ANOTHER) {
            return Optional.of(kind + " is for a return revised after it was furnished, and this one was not. If it was, enter the day it"
                    + " was revised and the regime the first return used");
        }
        String because = actual == Timing.IN_PLACE_OF_ANOTHER ? "this return is revised" : late.orElse("this return is not late");
        return Optional.of(kind + " is for a return furnished " + (asked.get().timing() == Timing.BY_THE_DUE_DATE ? "by " : "after ")
                + due + ", the day it is due, and " + because + ". " + rightKind(dates, actual, inputs));
    }

    private static String rightKind(ReturnDueDates dates, Timing actual, EngineInputs inputs) {
        return dates.furnished(actual).stream()
                .map(dated -> closed(dated, inputs).or(dated::noFormBecause).orElseGet(() -> "Ask for " + dated.kind()))
                .collect(Collectors.joining(". "));
    }

    /** Why {@code dated} can no longer be furnished: its last day passed before the return was, or passed with none furnished. */
    private static Optional<String> closed(DatedKind dated, EngineInputs inputs) {
        Optional<LocalDate> furnishedOn = dated.timing() == Timing.IN_PLACE_OF_ANOTHER
                ? inputs.filing().revisedReturn().map(FilingFacts.RevisedReturn::furnishedOn) : inputs.filing().furnishedOn();
        LocalDate day = furnishedOn.orElse(inputs.asOfDate());
        return dated.lastDay().map(last -> firstAfter(inputs.taxYear().endsOn(), last)).filter(day::isAfter)
                .map(last -> "The last day for " + dated.kind() + " was " + last + ", and this return was "
                        + (furnishedOn.isPresent() ? "furnished on " + day
                                : "not furnished by " + day + "; if it was, enter the day")
                        + ". Only an updated return is left, which this app does not cover");
    }

    private static LocalDate firstAfter(LocalDate taxYearEnd, MonthDay day) {
        LocalDate sameYear = day.atYear(taxYearEnd.getYear());
        return sameYear.isAfter(taxYearEnd) ? sameYear : day.atYear(taxYearEnd.getYear() + 1);
    }
}
