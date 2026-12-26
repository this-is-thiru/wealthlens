package com.thiru.wealthlens.tax.planning.workspace.importing;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Finds the rows of a salary sheet that only add up the rows above them (W-802). A row is one where it is named as a total and its
 * amount is the sum, since the last total or from the top: a name alone would drop pay that was mislabelled, and a sum alone would
 * drop an allowance that happens to equal the pay above it.
 */
final class SheetTotals {

    private static final Pattern TOTAL_NAME = Pattern.compile("\\b(sub-?total|total|gross|ctc|cost to company)\\b");

    /** Sheets show rounded amounts, so each row added may be out by up to a rupee. */
    private static final Money ROUNDING_PER_ROW = Money.of("1");

    private final List<Counted> fromTheTop = new ArrayList<>();
    private final List<Counted> sinceLastTotal = new ArrayList<>();

    private record Counted(int row, Money amount) {
    }

    static boolean isNamedTotal(String label) {
        return TOTAL_NAME.matcher(label.toLowerCase(Locale.ROOT)).find();
    }

    /** Counts a row that is no total towards the totals below it. */
    void count(int row, Money amount) {
        Counted counted = new Counted(row, amount);
        fromTheTop.add(counted);
        sinceLastTotal.add(counted);
    }

    /** The rows that {@code amount} adds up, where a row of this name and amount is their total. */
    Optional<List<Integer>> addedBy(String label, Money amount) {
        if (!isNamedTotal(label)) {
            return Optional.empty();
        }
        for (List<Counted> rows : List.of(sinceLastTotal, fromTheTop)) {
            if (!rows.isEmpty() && isSumOf(rows, amount)) {
                List<Integer> added = rows.stream().map(Counted::row).toList();
                sinceLastTotal.clear();
                return Optional.of(added);
            }
        }
        return Optional.empty();
    }

    private static boolean isSumOf(List<Counted> rows, Money amount) {
        Money sum = rows.stream().map(Counted::amount).reduce(Money.ZERO, Money::plus);
        Money difference = Money.max(sum, amount).minus(Money.min(sum, amount));
        return difference.isLessThanOrEqual(ROUNDING_PER_ROW.times(rows.size()));
    }
}
