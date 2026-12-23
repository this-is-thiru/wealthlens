package com.thiru.wealthlens.taxengine.api;

import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.rules.definition.ReturnDueDates;
import com.thiru.wealthlens.taxengine.rules.definition.ReturnDueDates.DatedKind;
import com.thiru.wealthlens.taxengine.rules.definition.ReturnDueDates.Timing;
import com.thiru.wealthlens.taxengine.rules.id.ReturnKind;
import java.time.LocalDate;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Whether a kind of return fits the day the inputs' return is furnished (W-629): a late one is another kind, under another
 * sub-section, than one furnished by the due date, and has a last day of its own. The kinds, their timing and that day are the
 * year's data.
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
        Timing actual = late.isPresent() ? Timing.AFTER_THE_DUE_DATE : Timing.BY_THE_DUE_DATE;
        if (asked.get().timing() == actual) {
            return closed(asked.get(), inputs).or(asked.get()::noFormBecause);
        }
        return Optional.of(kind + " is for a return furnished " + (late.isPresent() ? "by " : "after ") + due
                + ", the day it is due, and " + late.orElse("this return is not late") + ". " + rightKind(dates, actual, inputs));
    }

    private static String rightKind(ReturnDueDates dates, Timing actual, EngineInputs inputs) {
        return dates.furnished(actual).stream()
                .map(dated -> closed(dated, inputs).or(dated::noFormBecause).orElseGet(() -> "Ask for " + dated.kind()))
                .collect(Collectors.joining(". "));
    }

    /** Why {@code dated} can no longer be furnished: its last day passed before the return was, or passed with none furnished. */
    private static Optional<String> closed(DatedKind dated, EngineInputs inputs) {
        LocalDate day = inputs.filing().furnishedOn().orElse(inputs.asOfDate());
        return dated.lastDay().map(last -> last.atYear(inputs.taxYear().endsOn().getYear())).filter(day::isAfter)
                .map(last -> "The last day for " + dated.kind() + " was " + last + ", and this return was "
                        + (inputs.filing().furnishedOn().isPresent() ? "furnished on " + day
                                : "not furnished by " + day + "; if it was, enter the day")
                        + ". Only an updated return is left, which this app does not cover");
    }
}
