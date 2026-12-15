package com.thiru.wealthlens.taxengine.node;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.rules.condition.ItemFacts;
import com.thiru.wealthlens.taxengine.rules.id.ItemFactId;

/** Facts a rule can test about the disposal itself. */
final class DisposalActionFacts {
    static final ItemFactId ACTION = new ItemFactId("capitalgains.disposal.action");

    private DisposalActionFacts() { }

    static String actionOf(CapitalGainsInput.Bucket bucket) {
        return bucket.facts().disposalAction().orElse("NONE");
    }

    static ItemFacts of(CapitalGainsInput.Bucket bucket) {
        return ItemFacts.of(ACTION, actionOf(bucket));
    }
}
