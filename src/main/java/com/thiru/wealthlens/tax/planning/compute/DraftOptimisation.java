package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.Optimisation;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the optimiser suggests for a draft, with how likely the employer is to agree to each move (A2.6; W-238f C1a).
 * The engine's answer passes through unchanged; HR support is {@code tax.planning}'s product data, so it is joined
 * here, never in the engine.
 *
 * @param optimisation the engine's answer
 * @param hrSupport one entry per changed component, in the answer's order, then per changed fund. An amount that only
 *     follows another has none of its own: it moves with what it follows (W-238d). Nor has an employee's own
 *     contribution: it is the employee's declaration, not a structure the employer agrees to (W-238k C5a)
 * @param names what a page calls each amount the answer changes and each it follows, by the code the answer gives it (W-818)
 */
public record DraftOptimisation(Optimisation optimisation, List<HrSupport> hrSupport, Map<String, String> names) {

    public DraftOptimisation {
        hrSupport = List.copyOf(hrSupport);
        names = Map.copyOf(names);
    }

    /**
     * The answer with each move's value from {@code table} and its name from {@code payNames}, the year's.
     *
     * @throws IllegalStateException where the year names no such amount
     */
    static DraftOptimisation of(Optimisation optimisation, HrSupportTable table, Map<String, String> payNames) {
        List<HrSupport> support = Stream.concat(
                        optimisation.changes().pay().stream().map(Optimisation.Change::component),
                        optimisation.changes().funds().stream().map(Optimisation.FundChange::fund))
                .map(name -> new HrSupport(name, table.likelihoodOf(name)))
                .toList();
        return new DraftOptimisation(optimisation, support, namesOf(optimisation.changes(), payNames));
    }

    private static Map<String, String> namesOf(Optimisation.Changes changes, Map<String, String> payNames) {
        return Stream.of(Stream.concat(changes.pay().stream(), changes.contributions().stream()).map(Optimisation.Change::component),
                        changes.funds().stream().map(Optimisation.FundChange::fund),
                        changes.following().stream().flatMap(change -> Stream.concat(Stream.of(change.name()), change.follows().stream())))
                .flatMap(Function.identity()).distinct()
                .collect(Collectors.toUnmodifiableMap(Function.identity(), code -> nameOf(code, payNames)));
    }

    private static String nameOf(String code, Map<String, String> payNames) {
        String name = payNames.get(code);
        if (name == null) {
            throw new IllegalStateException("The year has no name for " + code);
        }
        return name;
    }

    /**
     * One move's HR support.
     *
     * @param name the component's code or the fund's {@code EmployerFund} name, as the change names it
     * @param likelihood the table's value; the table covers every name that can move (W-238f C3a, W-238g C4a)
     */
    public record HrSupport(String name, HrSupportLikelihood likelihood) {
    }
}
