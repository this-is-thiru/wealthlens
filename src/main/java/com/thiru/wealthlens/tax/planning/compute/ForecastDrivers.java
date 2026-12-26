package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

/**
 * The rules that most drive a forecast (F29.3; W-113a C1a): each rule's lines totalled on the return and in an employer's
 * view, ranked by the difference. Only lines that put an amount into the total or take one out — income, an exemption, a
 * deduction, a set-off — and what only a return charges, interest and fees, are compared; a tax, relief, rounding or
 * measure moves with every line above it and would rank first on every draft, explaining nothing.
 */
final class ForecastDrivers {

    private static final Set<String> COMPARED_KINDS = Set.of("INCOME", "EXEMPTION", "DEDUCTION", "SET_OFF", "INTEREST", "FEE");

    /**
     * Charged only on a return: an employer deducts the bill, so the interest the engine reckons inside an employer's view
     * (no tax credited there) is no part of it.
     */
    private static final Set<String> RETURN_ONLY_KINDS = Set.of("INTEREST", "FEE");
    private static final int SHOWN = 3;

    private ForecastDrivers() {
    }

    /** At most three, the largest difference first, ties by rule id; a rule equal on both sides is none. */
    static List<DraftForecast.Driver> ranked(ComputedTax onReturn, ComputedTax inEmployersView, UnaryOperator<String> names) {
        Map<String, Money> returned = totals(onReturn, COMPARED_KINDS);
        Map<String, Money> employers = totals(inEmployersView, employersKinds());
        Map<String, String> kinds = kinds(onReturn);
        kinds(inEmployersView).forEach(kinds::putIfAbsent);
        Set<String> rules = union(returned.keySet(), employers.keySet());
        return rules.stream()
                .map(rule -> new DraftForecast.Driver(rule, names.apply(rule), kinds.get(rule), returned.getOrDefault(rule, Money.ZERO),
                        employers.getOrDefault(rule, Money.ZERO)))
                .filter(driver -> driver.onReturn().compareTo(driver.inEmployersView()) != 0)
                .sorted(Comparator.comparing(ForecastDrivers::difference).reversed()
                        .thenComparing(DraftForecast.Driver::rule))
                .limit(SHOWN)
                .toList();
    }

    private static Money difference(DraftForecast.Driver driver) {
        Money difference = driver.onReturn().minus(driver.inEmployersView());
        return difference.isLessThan(Money.ZERO) ? Money.ZERO.minus(difference) : difference;
    }

    private static Set<String> employersKinds() {
        Set<String> kinds = new TreeSet<>(COMPARED_KINDS);
        kinds.removeAll(RETURN_ONLY_KINDS);
        return kinds;
    }

    private static Set<String> union(Set<String> first, Set<String> second) {
        Set<String> union = new TreeSet<>(first);
        union.addAll(second);
        return union;
    }

    private static Map<String, Money> totals(ComputedTax computed, Set<String> compared) {
        Map<String, Money> totals = new TreeMap<>();
        for (ComputedTax.Step step : computed.workings().trace()) {
            if (compared.contains(step.kind())) {
                step.out().ifPresent(out -> totals.merge(step.rule(), out, Money::plus));
            }
        }
        return totals;
    }

    private static Map<String, String> kinds(ComputedTax computed) {
        Map<String, String> kinds = new TreeMap<>();
        computed.workings().trace().stream().filter(step -> COMPARED_KINDS.contains(step.kind()))
                .forEach(step -> kinds.putIfAbsent(step.rule(), step.kind()));
        return kinds;
    }
}
