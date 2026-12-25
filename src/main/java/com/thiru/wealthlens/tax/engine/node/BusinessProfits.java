package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.BusinessHead;
import com.thiru.wealthlens.tax.engine.pipeline.SetOffRows;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The business head's profits while losses are set off against them, the speculation business apart from any other, since a
 * speculation loss may reach only the first (2025 s.113; 1961 s.73; W-622a). A part of {@link SetOffNode}, lowered in place as
 * each loss is absorbed, as {@link CapitalGainsAbsorption} is for the capital-gains parts.
 */
final class BusinessProfits {

    /**
     * The two businesses, in the order a loss that may reach both takes from them: a declared order, the Acts prescribing none.
     * Speculation profit is taken last, because a speculation loss can meet nothing else.
     */
    enum Business {
        OTHER(HeadCode.BUSINESS_OR_PROFESSION.name()),
        SPECULATION(SetOffRows.SPECULATION_BUSINESS);

        private final String row;

        Business(String row) {
            this.row = row;
        }

        /** Its row in {@link SetOffRows}. */
        String row() {
            return row;
        }
    }

    private final Map<Business, Money> profits = new EnumMap<>(Business.class);

    BusinessProfits(BusinessHead head) {
        profits.put(Business.OTHER, Money.max(head.otherBusiness(), Money.ZERO));
        profits.put(Business.SPECULATION, Money.max(head.speculation(), Money.ZERO));
    }

    /** What is left of the profits of {@code reached}. */
    Money of(Set<Business> reached) {
        return reached.stream().map(profits::get).reduce(Money.ZERO, Money::plus);
    }

    /** What is left of both. */
    Money total() {
        return of(Set.of(Business.values()));
    }

    /** What is left of each now, by its row. */
    Map<String, Money> byRow() {
        return profits.entrySet().stream().collect(Collectors.toMap(entry -> entry.getKey().row(), Map.Entry::getValue));
    }

    /** Takes {@code amount}, which is at most what they hold, from the profits of {@code reached}; returns what each gave, by its row. */
    Map<String, Money> take(Money amount, Set<Business> reached) {
        Money remaining = amount;
        Map<String, Money> takenByRow = new HashMap<>();
        for (Business business : Business.values()) {
            if (reached.contains(business)) {
                Money taken = Money.min(remaining, profits.get(business));
                profits.put(business, profits.get(business).minus(taken));
                takenByRow.put(business.row(), taken);
                remaining = remaining.minus(taken);
            }
        }
        if (remaining.isGreaterThan(Money.ZERO)) {
            throw new IllegalArgumentException("A set-off of " + amount + " is more than the business profits it may reach hold");
        }
        return takenByRow;
    }
}
