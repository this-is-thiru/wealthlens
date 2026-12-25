package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;

/**
 * The row a step applies, as its rule set chose it, with the version that governs the year — what a trace line names
 * and cites (D-252). Carried together so a step never names a row its set did not choose.
 */
record GoverningRow(RuleId id, RuleVersion version) {

    /** The row {@code set} gives this computation, and its governing version. */
    static GoverningRow of(NodeContext ctx, RuleSetId set) {
        RuleRow row = ctx.ruleOf(set);
        return new GoverningRow(row.id(), TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal()));
    }
}
