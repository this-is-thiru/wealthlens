package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.condition.Condition;
import com.thiru.wealthlens.tax.engine.rules.condition.Declared;
import com.thiru.wealthlens.tax.engine.rules.condition.HasIncomeUnderHead;
import com.thiru.wealthlens.tax.engine.rules.definition.ReturnDueDates;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.time.LocalDate;
import java.util.List;

/**
 * When a tax year's return may be furnished, as the year's pack states it (W-761). The law's days: an extension the Department grants is
 * not among them until the pack holds it.
 *
 * @param dueDays in the order they are tried: the first whose facts all hold of the person is theirs, and the last, for anyone else, has none
 * @param lastDays the last day for each kind of return that has one, such as a late or a revised return
 */
public record FilingDates(List<DueDay> dueDays, List<LastDay> lastDays) {

    public FilingDates {
        dueDays = List.copyOf(dueDays);
        lastDays = List.copyOf(lastDays);
    }

    /**
     * A day a return is due by.
     *
     * @param when what must hold of the person: a head they have income under, or a question of the year's they answer yes to, by code
     */
    public record DueDay(LocalDate dueOn, List<String> when) {

        public DueDay {
            when = List.copyOf(when);
        }
    }

    /**
     * The last day for a kind of return.
     *
     * @param returnKind its code, as {@link TaxYearChoices#returnKinds()} gives it
     * @param timing {@code BY_THE_DUE_DATE}, {@code AFTER_THE_DUE_DATE} or {@code IN_PLACE_OF_ANOTHER}
     */
    public record LastDay(String returnKind, String timing, LocalDate on) {
    }

    static FilingDates of(ReturnDueDates dates, TaxYearId year) {
        LocalDate yearEnd = year.endsOn();
        return new FilingDates(
                dates.days().stream().map(day -> new DueDay(ReturnKindTiming.firstAfter(yearEnd, day.dueOn()),
                        day.when().stream().map(FilingDates::codeOf).toList())).toList(),
                dates.kinds().stream().flatMap(kind -> kind.lastDay().stream()
                        .map(last -> new LastDay(kind.kind().value(), kind.timing().name(), ReturnKindTiming.firstAfter(yearEnd, last)))).toList());
    }

    private static String codeOf(Condition condition) {
        return switch (condition) {
            case HasIncomeUnderHead income -> income.head().name();
            case Declared declared -> declared.code().value();
            default -> throw new IllegalStateException("A return's due day turns on a condition with no code: " + condition.describe());
        };
    }
}
