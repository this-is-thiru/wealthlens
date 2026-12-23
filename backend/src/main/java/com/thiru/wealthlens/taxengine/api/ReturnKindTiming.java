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
 * sub-section, than one furnished by the due date. The kinds and their timing are the year's data.
 */
final class ReturnKindTiming {

    private ReturnKindTiming() {
    }

    /**
     * Why no form is chosen for {@code kind}: it is the other timing's, or the year's rules name no form for it. Empty where the
     * due day does not decide the kind, such as an answer to a notice.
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
            return asked.get().noFormBecause();
        }
        return Optional.of(kind + " is for a return furnished " + (late.isPresent() ? "by " : "after ") + due
                + ", the day it is due, and " + late.orElse("this return is not late") + ". " + rightKind(dates, actual));
    }

    private static String rightKind(ReturnDueDates dates, Timing actual) {
        return dates.furnished(actual).stream()
                .map(dated -> dated.noFormBecause().orElseGet(() -> "Ask for " + dated.kind())).collect(Collectors.joining(". "));
    }
}
