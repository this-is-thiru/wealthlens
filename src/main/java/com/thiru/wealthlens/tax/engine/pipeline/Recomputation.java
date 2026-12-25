package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;

/**
 * A slot recomputed as it would be had an earlier slot held another value.
 *
 * <p>Surcharge marginal relief needs U, the tax at exactly a threshold, and {@code DR 06} G3.2 calls
 * re-entering the computation "the only honest way to get U when the slab ladder, special-rate split and
 * rebate all bear on it" — pricing it in the asking node would duplicate those nodes (D-086). Only the
 * runner holds the graph, so the runner supplies this; a node reaches it through
 * {@link NodeContext#recomputed}, which holds it to the slots it declared.
 */
@FunctionalInterface
public interface Recomputation {

    /** {@code target} as it would be had {@code pinned} been {@code value}. */
    NodeValue recompute(NodeId target, NodeId pinned, NodeValue value);

    /**
     * {@code target} as the same pipeline computes it on {@code other} inputs — the tax due had some income not arisen,
     * for the deferment relief (2025 s.425(4); W-112a). Only the runner can answer; anything else refuses.
     */
    /** Recompute with individual bucket incomes omitted from their heads. */
    default NodeValue recomputeOn(NodeId target, EngineInputs other, IncomeProjection projection) {
        if (IncomeProjection.ALL.equals(projection)) {
            return recomputeOn(target, other);
        }
        throw new IllegalStateException("This context cannot recompute with an income projection");
    }

    default NodeValue recomputeOn(NodeId target, EngineInputs other) {
        throw new IllegalStateException("This context cannot re-run the computation on other inputs to compute " + target
                + "; only a pipeline run, or a test recomputation that supplies it, can");
    }
}
