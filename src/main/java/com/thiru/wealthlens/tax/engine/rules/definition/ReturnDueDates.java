package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.condition.Condition;
import com.thiru.wealthlens.tax.engine.rules.condition.ConditionContext;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The day a return is due in the year after the tax year, by who furnishes it (2025 s.263(1)(c) Table; 1961 s.139(1)
 * Explanation 2 Table; W-628). A definition and not conditions on rows, since a law row cannot read the heads a person has
 * income under ({@code PackValidator} C-4).
 *
 * @param days in the order they are tried: the first whose conditions all hold is the person's, and the last, for anyone
 *     else, has none
 * @param kinds the kinds of return the due day decides between (W-629); one not listed, such as an answer to a notice, turns on
 *     no due day
 */
public record ReturnDueDates(List<DueDay> days, List<DatedKind> kinds) implements RuleDefinition {

    public ReturnDueDates {
        if (days == null || days.isEmpty() || !days.getLast().when().isEmpty()) {
            throw new IllegalArgumentException("Return due dates need a last day for anyone else, with no condition");
        }
        if (kinds == null || kinds.stream().map(DatedKind::kind).distinct().count() != kinds.size()) {
            throw new IllegalArgumentException("Return due dates name each kind of return once, and none as an empty list");
        }
        days = List.copyOf(days);
        kinds = List.copyOf(kinds);
    }

    /** The kind named {@code kind}, where the due day decides it. */
    public Optional<DatedKind> dated(ReturnKind kind) {
        return kinds.stream().filter(dated -> dated.kind().equals(kind)).findFirst();
    }

    /** The kinds of a return furnished in time, of a late one, or of a revised one. */
    public List<DatedKind> furnished(Timing timing) {
        return kinds.stream().filter(dated -> dated.timing() == timing).toList();
    }

    /** Whether a return is furnished by the day it is due, after it, or in place of one already furnished (W-631). */
    public enum Timing {
        BY_THE_DUE_DATE, AFTER_THE_DUE_DATE, IN_PLACE_OF_ANOTHER
    }

    /**
     * A kind of return the due day decides.
     *
     * @param lastDay the last day it may be furnished on, the first such day after the tax year ends (W-629b); empty where the due day is its last
     * @param noFormBecause why the year's forms are not offered for it, told to whoever asks; empty where a form serves it
     */
    public record DatedKind(ReturnKind kind, Timing timing, Optional<MonthDay> lastDay, Optional<String> noFormBecause) {

        public DatedKind {
            if (kind == null || timing == null || lastDay == null || noFormBecause == null
                    || noFormBecause.filter(String::isBlank).isPresent()) {
                throw new IllegalArgumentException("A dated kind of return needs its kind, its timing, any last day and, where no form serves it, why");
            }
        }
    }

    /**
     * One day of the Table.
     *
     * @param dueOn the day of the year the return is due on or before
     * @param when what must hold of the person for it; empty for anyone else
     */
    public record DueDay(MonthDay dueOn, List<Condition> when) {

        public DueDay {
            if (dueOn == null || when == null) {
                throw new IllegalArgumentException("A return's due day needs its day and its conditions, empty for none");
            }
            when = List.copyOf(when);
        }

        private boolean isRuledOutBy(ConditionContext facts) {
            return when.stream().anyMatch(condition -> unansweredIn(condition, facts).isEmpty() && !condition.holds(facts));
        }

        private Set<DeclarationCode> unanswered(ConditionContext facts) {
            return when.stream().flatMap(condition -> unansweredIn(condition, facts).stream()).collect(Collectors.toSet());
        }

        private static Set<DeclarationCode> unansweredIn(Condition condition, ConditionContext facts) {
            return condition.declarationsRead().stream().filter(code -> !facts.declarations().isAnswered(code))
                    .collect(Collectors.toSet());
        }
    }

    /**
     * The days the return may be due on: one where every question that decides it is answered, else each day an answer could
     * lead to, in the Table's order.
     */
    public List<DueDay> openTo(ConditionContext facts) {
        List<DueDay> open = new ArrayList<>();
        for (DueDay day : days) {
            if (day.isRuledOutBy(facts)) {
                continue;
            }
            open.add(day);
            if (day.unanswered(facts).isEmpty()) {
                break;
            }
        }
        return List.copyOf(open);
    }

    /** The questions left unanswered that decide between the days {@link #openTo} gives; none where it gives one. */
    public Set<DeclarationCode> unanswered(ConditionContext facts) {
        return openTo(facts).stream().flatMap(day -> day.unanswered(facts).stream()).collect(Collectors.toSet());
    }
}
