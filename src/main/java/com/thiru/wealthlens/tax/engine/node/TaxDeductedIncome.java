package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import java.util.List;
import java.util.stream.Stream;

/**
 * Tax deducted from an item of other-source income, counted as income received (2025 s.396(a); 1961 s.198; W-089d, D-1552).
 * The head counts this tax before allocating exemptions. Downstream nodes read the resulting charged items.
 */
final class TaxDeductedIncome {

    private static final BaseId TAX_DEDUCTED = new BaseId("TAX_DEDUCTED");

    private TaxDeductedIncome() {
    }

    /** The entered items, each with the tax deducted from it counted as received. */
    static List<OtherSourceItem> items(NodeContext ctx) {
        return asEntered(ctx).stream()
                .map(item -> item.taxDeducted().isGreaterThan(Money.ZERO) ? item.includingTax(included(ctx, item)) : item)
                .toList();
    }

    static List<OtherSourceItem> asEntered(NodeContext ctx) {
        EnteredFacts entered = ctx.inputs().entered();
        return Stream.concat(entered.otherSourceItems().stream(),
                entered.incomeOfOthers().stream().map(IncomeOfAnother::item)).toList();
    }

    /** How much of the item's tax deducted the year's row counts as income received. */
    static Money included(NodeContext ctx, OtherSourceItem item) {
        return TemporallyApportionedCap.apply(ctx.ruleOf(RuleSetIds.RS_OS_TAX_DEDUCTED), ctx.inputs().temporal(),
                CapContext.of(TAX_DEDUCTED, item.taxDeducted())).value();
    }
}
