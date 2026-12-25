package com.thiru.wealthlens.tax.engine.rules.condition;

/**
 * The year's figure under a head is a loss — r.164(2)(c)'s "does not have any loss under the head" read as the
 * year's loss, before set-off (W-090c1b1, D-527).
 *
 * <p>For capital gains it is the loss no gain absorbed. A late return ends that loss, so it is not one to carry forward
 * ({@link HasLossCarriedForward}), yet it is still no gain a form for long-term gains alone may hold (W-630).
 *
 * @param head the head
 */
public record HasLossUnderHead(HeadCode head) implements Condition {

    public HasLossUnderHead {
        if (head == null) {
            throw new IllegalArgumentException("HasLossUnderHead must name a head");
        }
    }

    @Override
    public boolean holds(ConditionContext ctx) {
        return ctx.returnFacts().hasLossUnder(head);
    }

    @Override
    public String describe() {
        return "there is a loss of the year under the head " + head;
    }
}
