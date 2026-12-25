package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import java.util.List;

/**
 * Tax deducted from an item of other-source income, counted as income received (2025 s.396(a); 1961 s.198; W-089d, D-1552).
 * Every node that reads the entered items reads them through here, so the head, the deposit-interest deduction and the
 * surcharge on dividends work on one amount.
 */
final class TaxDeductedIncome {

    private static final BaseId TAX_DEDUCTED = new BaseId("TAX_DEDUCTED");

    private TaxDeductedIncome() {
    }

    /** The entered items, each with the tax deducted from it counted as received. */
    static List<OtherSourceItem> items(NodeContext ctx) {
        return ctx.inputs().entered().otherSourceItems().stream()
                .map(item -> item.taxDeducted().isGreaterThan(Money.ZERO) ? item.includingTax(included(ctx, item)) : item)
                .toList();
    }

    /** How much of the item's tax deducted the year's row counts as income received. */
    static Money included(NodeContext ctx, OtherSourceItem item) {
        return TemporallyApportionedCap.apply(ctx.ruleOf(RuleSetIds.RS_OS_TAX_DEDUCTED), ctx.inputs().temporal(),
                CapContext.of(TAX_DEDUCTED, item.taxDeducted())).value();
    }
}
