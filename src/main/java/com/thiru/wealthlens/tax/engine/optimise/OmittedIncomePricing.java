package com.thiru.wealthlens.tax.engine.optimise;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.pipeline.NodeRegistry;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * How much tax an omitted other-source income item adds to the bill, measured by a second run of the shipped pipeline with
 * the omitted amount appended ({@code DR 20} F33; W-324 C2a). Any deduction, rebate, surcharge, or cess that applies to
 * {@code kind} under {@code regime} is applied inside the engine run.
 */
public final class OmittedIncomePricing {

    private OmittedIncomePricing() {
    }

    /**
     * @return the rise in {@code tax.netpayable} when {@code omitted} of {@code kind} is added, floored at nil
     * @throws IllegalArgumentException where {@code omitted} is not above nil — there is nothing to price, and a silent
     *     nil would hide a mistyped entry (W-489c C5)
     */
    public static Money price(NodeRegistry registry, RulePack pack, RegimeSpec regime, EngineInputs inputs,
            OtherSourceKind kind, Money omitted) {
        if (omitted == null || !omitted.isGreaterThan(Money.ZERO)) {
            throw new IllegalArgumentException("An omitted income amount must be above nil, but was " + omitted);
        }
        PipelineRunner.Result base = PipelineRunner.run(registry, pack, regime, inputs);
        EnteredFacts withOmitted = adding(kind, omitted).apply(inputs.entered());
        EngineInputs second = new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), withOmitted,
                inputs.assessee(), inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(),
                inputs.filing());
        PipelineRunner.Result raised = PipelineRunner.run(registry, pack, regime, second);
        return DeductionRoomPricing.bill(raised).minus(DeductionRoomPricing.bill(base)).floorAtZero();
    }

    static UnaryOperator<EnteredFacts> adding(OtherSourceKind kind, Money omitted) {
        return facts -> {
            List<OtherSourceItem> extended = new ArrayList<>(facts.otherSourceItems());
            extended.add(new OtherSourceItem(kind, omitted, Money.ZERO, Money.ZERO, Money.ZERO, false, Optional.empty(), Money.ZERO));
            return facts.withOtherSourceItems(extended);
        };
    }
}
