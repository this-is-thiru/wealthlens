package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import java.util.Map;

/** Facts a rule can test about the disposal itself. */
final class DisposalActionFacts {
    static final ItemFactId ACTION = new ItemFactId("capitalgains.disposal.action");

    private DisposalActionFacts() { }

    static String actionOf(CapitalGainsInput.BucketFacts facts) {
        return facts.disposalAction().orElse("NONE");
    }

    static ItemFacts of(CapitalGainsInput.Bucket bucket) {
        return new ItemFacts(Map.of(ACTION, actionOf(bucket.facts())), Map.of(),
                Map.of(CapitalGainsTerm.TRANSFERRED_ON, bucket.facts().transferredOn()));
    }
}
