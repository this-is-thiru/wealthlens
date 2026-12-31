package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.pipeline.IncomeProjection;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.definition.DefermentInterest;
import com.thiru.wealthlens.tax.engine.rules.definition.DefermentInterest.RelievedIncome;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The relief from deferment interest at one instalment date (2025 s.425(4); 1961 s.234C(1) first proviso; W-112a,
 * D-660): the tax on the relieved incomes that arose after the date is left out of the tax due on the returned income
 * there, where it was paid after the date and by the rule's paid-by day.
 *
 * <p>That tax is the tax due on the returned income less the same tax had those incomes not arisen, the pipeline run again
 * without them, because (b) measures it "had such income been part of total income" and leaving an income out can move
 * the slab tax on the rest. Capital gains carry their transfer date; a dividend reaches the relief only with the date it was
 * received. The other two incomes the section names have no head here, so nothing of theirs is entered to leave out.
 */
final class DefermentRelief {

    /** What s.425(6) and Explanation 2 count as a dividend among the kinds an assessee enters. */
    private static final Set<OtherSourceKind> DIVIDENDS = Set.of(OtherSourceKind.DIVIDEND, OtherSourceKind.DEEMED_DIVIDEND);

    private final NodeContext ctx;

    private final Set<RelievedIncome> relieved;

    private final LocalDate paidBy;

    private final FilingFacts filing;

    private final Money due;

    /**
     * One date's relief.
     *
     * @param leftOut the tax left out of the date's share, nil where none
     * @param reason what the trace line says of it; {@code Optional.empty()} where no relieved income arose after the date
     * @param arising the tax on relieved income arising after the date, nil where none (W-327e1, D-690)
     * @param paidAfter the advance tax paid after the date and by the day relief asks, nil where no income arose
     */
    record AtDate(Money leftOut, Optional<String> reason, Money arising, Money paidAfter) {

        static final AtDate NONE = new AtDate(Money.ZERO, Optional.empty(), Money.ZERO, Money.ZERO);

        /** Whether relieved income arose after the date at all, relieved or not. */
        boolean arose() {
            return reason.isPresent();
        }

        /** Whether its tax is left out. */
        boolean relieved() {
            return leftOut.isGreaterThan(Money.ZERO);
        }
    }

    DefermentRelief(NodeContext ctx, DefermentInterest rule, Money due) {
        this.ctx = ctx;
        this.relieved = Set.copyOf(rule.relievedIncomes());
        this.paidBy = AdvanceTaxNode.inFinancialYear(ctx, rule.relievedIfPaidBy());
        this.filing = ctx.inputs().filing();
        this.due = due;
    }

    /** The relief at {@code date}: the tax on relieved income arising after it, where (b) holds. */
    AtDate at(LocalDate date) {
        Optional<WithoutIncome> without = withoutIncomeArisingAfter(date);
        if (without.isEmpty()) {
            return AtDate.NONE;
        }
        Money dueWithout = ((MoneyValue) ctx.recomputedOn(NodeIds.TAX_NETPAYABLE, without.get().inputs(), without.get().projection())).amount()
                .minus(filing.taxAtSource()).floorAtZero();
        Money leftOut = due.minus(dueWithout).floorAtZero();
        if (!leftOut.isGreaterThan(Money.ZERO)) {
            return AtDate.NONE;
        }
        Money paidAfter = filing.advanceTaxPaidBy(paidBy).minus(filing.advanceTaxPaidBy(date));
        if (paidAfter.isLessThan(leftOut)) {
            return new AtDate(Money.ZERO, Optional.of("not relieved: the " + leftOut + " of tax on income arising after "
                    + date + " was not paid after it by " + paidBy + " (" + paidAfter + " was)"), leftOut, paidAfter);
        }
        return new AtDate(leftOut, Optional.of("relieved " + leftOut + ": tax on income arising after " + date
                + ", paid after it by " + paidBy), leftOut, paidAfter);
    }

    /** The day by which the tax on relieved income must be paid, in the year. */
    LocalDate paidBy() {
        return paidBy;
    }

    /** Whether a dividend the relief would reach was entered without the date it was received. */
    boolean hasUndatedDividend() {
        return relieved.contains(RelievedIncome.DIVIDEND) && TaxDeductedIncome.asEntered(ctx).stream()
                .anyMatch(item -> DIVIDENDS.contains(item.kind()) && item.receivedOn().isEmpty());
    }

    private record WithoutIncome(EngineInputs inputs, IncomeProjection projection) { }

    private Optional<WithoutIncome> withoutIncomeArisingAfter(LocalDate date) {
        EngineInputs inputs = ctx.inputs();
        CapitalGainsInput gains = inputs.capitalGains();
        Set<Integer> later = IntStream.range(0, gains.buckets().size())
                .filter(index -> gains.buckets().get(index).facts().transferredOn().isAfter(date))
                .boxed().collect(Collectors.toUnmodifiableSet());
        IncomeProjection projection = new IncomeProjection(
                relieved.contains(RelievedIncome.CAPITAL_GAINS) ? later : Set.of(),
                relieved.contains(RelievedIncome.DIVIDEND) ? later : Set.of());
        List<OtherSourceItem> items = relieved.contains(RelievedIncome.DIVIDEND)
                ? inputs.entered().otherSourceItems().stream().filter(item -> !arisesAfter(item, date)).toList()
                : inputs.entered().otherSourceItems();
        List<IncomeOfAnother> others = inputs.entered().incomeOfOthers();
        if (relieved.contains(RelievedIncome.DIVIDEND)) {
            others = others.stream().filter(entry -> !arisesAfter(entry.item(), date)).toList();
        }
        if (projection.equals(IncomeProjection.ALL) && items.size() == inputs.entered().otherSourceItems().size()
                && others.size() == inputs.entered().incomeOfOthers().size()) {
            return Optional.empty();
        }
        EngineInputs without = new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(),
                inputs.entered().withOtherSourceItems(items).withIncomeOfOthers(others), inputs.assessee(),
                inputs.family(), inputs.ledgers(), inputs.elections(), gains, filing);
        return Optional.of(new WithoutIncome(without, projection));
    }

    private static boolean arisesAfter(OtherSourceItem item, LocalDate date) {
        return DIVIDENDS.contains(item.kind()) && item.receivedOn().filter(on -> on.isAfter(date)).isPresent();
    }
}
