package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.YearPlan;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanChanges.How;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanChanges.StepChange;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The steps two sets do not share (W-945). */
final class PlanDifferences {

    static final String HOUSES = "The houses treated as your own home";
    static final String SET_OFF_ORDER = "The order a loss is set off in";

    private PlanDifferences() {
    }

    /** A plan's figures as compared: the draft as it stands, and one of its sets. */
    record Side(DraftPlan.Today today, Optional<DraftPlan.StepSet> set) {

        Money bill() {
            return set.map(DraftPlan.StepSet::bill).orElse(today.bill());
        }

        private String regime() {
            return set.map(DraftPlan.StepSet::regime).orElse(today.regime());
        }

        private String regimeName() {
            return set.map(DraftPlan.StepSet::regimeName).orElse(today.regimeName());
        }

        private Map<String, DraftPlan.Payment> payments() {
            return set.stream().flatMap(chosen -> chosen.payments().stream())
                    .collect(Collectors.toMap(DraftPlan.Payment::rule, Function.identity()));
        }
    }

    static List<StepChange> between(Side then, Side now) {
        List<StepChange> changes = new ArrayList<>();
        if (!then.regime().equals(now.regime())) {
            changes.add(new StepChange(YearPlan.Kind.REGIME, Optional.of(now.regime()), now.regimeName(), How.CHANGED, Optional.empty(),
                    Optional.empty()));
        }
        chosen(YearPlan.Kind.HOUSES, HOUSES, then.set().flatMap(DraftPlan.StepSet::ownResidences).map(PlanDifferences::ids),
                now.set().flatMap(DraftPlan.StepSet::ownResidences).map(PlanDifferences::ids)).ifPresent(changes::add);
        chosen(YearPlan.Kind.SET_OFF_ORDER, SET_OFF_ORDER, then.set().flatMap(DraftPlan.StepSet::absorptionOrder),
                now.set().flatMap(DraftPlan.StepSet::absorptionOrder)).ifPresent(changes::add);
        Map<String, DraftPlan.Payment> before = then.payments();
        Map<String, DraftPlan.Payment> after = now.payments();
        TreeSet<String> rules = new TreeSet<>(before.keySet());
        rules.addAll(after.keySet());
        rules.forEach(rule -> paid(rule, Optional.ofNullable(before.get(rule)), Optional.ofNullable(after.get(rule))).ifPresent(changes::add));
        return changes;
    }

    /** By id alone: a house renamed is the same choice. */
    private static List<String> ids(List<DraftElectionComparison.House> houses) {
        return houses.stream().map(DraftElectionComparison.House::id).toList();
    }

    private static Optional<StepChange> chosen(YearPlan.Kind kind, String plainName, Optional<List<String>> before,
            Optional<List<String>> after) {
        if (before.equals(after)) {
            return Optional.empty();
        }
        return Optional.of(new StepChange(kind, Optional.empty(), plainName, how(before.isPresent(), after.isPresent()), Optional.empty(),
                Optional.empty()));
    }

    private static Optional<StepChange> paid(String rule, Optional<DraftPlan.Payment> before, Optional<DraftPlan.Payment> after) {
        Optional<Money> sumBefore = before.map(DraftPlan.Payment::amount);
        Optional<Money> sumAfter = after.map(DraftPlan.Payment::amount);
        if (sumBefore.equals(sumAfter)) {
            return Optional.empty();
        }
        return Optional.of(new StepChange(YearPlan.Kind.PAYMENT, Optional.of(rule), after.or(() -> before).orElseThrow().plainName(),
                how(before.isPresent(), after.isPresent()), sumBefore, sumAfter));
    }

    private static How how(boolean was, boolean is) {
        if (was && is) {
            return How.CHANGED;
        }
        return is ? How.ADDED : How.GONE;
    }
}
