package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.InputsFingerprint;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePackLayer;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePackRef;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Walks the graph and collects the answer.
 *
 * <h2>It catches nothing</h2>
 *
 * <p>{@code 15-review-findings.md} B3, and {@code D-NOSILENT}. There is no {@code try} in this
 * class and there must never be one. The failure this prevents is the one the placeholder actually
 * had: a rule that could not be evaluated, caught, and silently replaced with zero — so a deduction
 * vanished and someone filed on the result. A computation that cannot be completed must stop, not
 * produce a smaller number. {@code ArchitectureTest.taxengine_does_not_swallow_failures} enforces
 * the same thing structurally.
 *
 * <h2>Order and scope come from the nodes</h2>
 *
 * <p>The pipeline names which nodes run; {@link TopologicalSort} decides when, from the edges they
 * declared; and each node evaluates through a context scoped to its own {@code requires()}, so
 * reading anything else throws rather than picking up whatever the ordering happened to leave
 * behind.
 */
public final class PipelineRunner {

    private PipelineRunner() {}

    /**
     * What one run produced.
     *
     * <p>Nested because it is this class's output shape and nothing else's.
     * {@code 23-architecture-consolidation.md} A6 keeps the durable answer, {@code TaxComputation}, free of
     * any date; {@code ComputationProjector} builds it from this (W-043), so the runner returns its own shape.
     *
     * @param order the nodes as evaluated, which is the canonical order for this graph
     * @param values every node's output, keyed by the slot it wrote
     * @param trace the whole explanation, renumbered into one ascending sequence
     * @param annotations what the nodes said about their lines, each at its line's place in {@code trace} (D-167)
     * @param inputs the fingerprint of what was computed from — half of the cache key
     * @param lawAndExec the pack layers that can change a number; {@code content} and {@code forms}
     *     are deliberately excluded, which is what makes an editorial revision free (G-11)
     */
    public record Result(
            List<NodeId> order,
            Map<NodeId, NodeValue> values,
            List<TraceLine> trace,
            List<TraceAnnotation> annotations,
            InputsFingerprint inputs,
            Map<RulePackLayer, RulePackRef> lawAndExec) {

        public Result {
            order = List.copyOf(order);
            values = Map.copyOf(values);
            trace = List.copyOf(trace);
            annotations = List.copyOf(annotations);
            lawAndExec = Map.copyOf(lawAndExec);
        }

        /** One node's output. */
        public NodeValue valueOf(NodeId node) {
            NodeValue value = values.get(node);
            if (value == null) {
                throw new IllegalArgumentException(
                        "This run produced no value for " + node + "; it ran " + order);
            }
            return value;
        }
    }

    /**
     * Run the regime's pipeline.
     *
     * @throws IllegalArgumentException if the pipeline names a node the registry does not hold, if
     *     the edges do not admit an order, or if a node requires a slot this pipeline does not
     *     produce
     */
    public static Result run(
            NodeRegistry registry, RulePack pack, RegimeSpec regime, EngineInputs inputs) {
        return run(registry, pack, regime, inputs, Set.of());
    }

    /**
     * The same run with {@code withheld} left out, each rule's line nil and saying so — the bill without a claim, to set
     * beside the bill with it (W-118 C1a).
     */
    public static Result run(
            NodeRegistry registry, RulePack pack, RegimeSpec regime, EngineInputs inputs, Set<RuleId> withheld) {
        if (registry == null || pack == null || regime == null || inputs == null || withheld == null) {
            throw new IllegalArgumentException(
                    "A pipeline run needs a registry, a pack, a regime, the inputs and the rules withheld; the engine"
                            + " fetches none of them for itself");
        }

        List<ComputationNode> ordered =
                TopologicalSort.of(registry.resolveAll(regime.pipeline().nodeRefs()));

        List<NodeId> order = new ArrayList<>(ordered.size());
        Map<NodeId, NodeValue> values = new LinkedHashMap<>();
        NodeContext context =
                NodeContext.forRun(pack, regime, inputs,
                        new RunRecomputation(ordered, pack, regime, inputs, values, withheld, IncomeProjection.ALL), withheld);
        List<TraceLine> trace = new ArrayList<>();
        List<TraceAnnotation> annotations = new ArrayList<>();

        for (ComputationNode node : ordered) {
            // No try/catch. A node that cannot evaluate stops the run -- D-NOSILENT.
            NodeResult result = node.evaluate(context.forNode(node));

            context.put(node.produces(), result.value());
            order.add(node.produces());
            values.put(node.produces(), result.value());
            appendTrace(result, trace, annotations);
        }

        return new Result(
                order,
                values,
                trace,
                annotations,
                InputsFingerprint.of(inputs),
                computationLayersOf(pack));
    }

    /** A node's lines joined to the run's running sequence, each annotation moved with the line it is about. */
    private static void appendTrace(NodeResult result, List<TraceLine> trace, List<TraceAnnotation> annotations) {
        Map<Integer, Integer> globalByLocal = new HashMap<>();
        for (TraceLine line : result.trace()) {
            globalByLocal.put(line.sequence(), trace.size() + 1);
            trace.add(renumbered(line, trace.size() + 1));
        }
        result.annotations().forEach(annotation -> annotations.add(
                new TraceAnnotation(globalByLocal.get(annotation.sequence()), annotation.notices())));
    }

    /**
     * Re-entry for one run (D-086): {@code target} as it would be had {@code pinned} been {@code value}.
     *
     * <p>Only the nodes that depend on {@code pinned} and that {@code target} depends on run again, in the
     * run's order, in a store of their own: seeded with {@code pinned = value} and with the run's values
     * for anything else they read, none of which depends on {@code pinned}. Their trace is discarded and
     * they cannot re-enter again; the run itself is untouched.
     *
     * @param computed the run's values so far, read and never written
     */
    private record RunRecomputation(
            List<ComputationNode> ordered,
            RulePack pack,
            RegimeSpec regime,
            EngineInputs inputs,
            Map<NodeId, NodeValue> computed,
            Set<RuleId> withheld, IncomeProjection projection)
            implements Recomputation {

        /**
         * @throws IllegalArgumentException if {@code target} does not depend on {@code pinned} — recomputing
         *     it would return the run's own value and pass for an answer
         */
        @Override
        public NodeValue recompute(NodeId target, NodeId pinned, NodeValue value) {
            Set<NodeId> affected = dependentsOf(pinned, ordered);
            if (!affected.contains(target)) {
                throw new IllegalArgumentException(target + " does not depend on " + pinned
                        + " in this pipeline, so it cannot be recomputed at another value of it");
            }
            Set<NodeId> needed = ancestorsOf(target, ordered);
            NodeContext store = NodeContext.forRun(pack, regime, inputs, (targetNode, pinnedNode, nodeValue) -> {
                throw new IllegalStateException("A pinned recomputation cannot re-enter");
            }, withheld, projection);
            store.put(pinned, value);
            NodeValue answer = value;
            for (ComputationNode node : ordered) {
                if (!affected.contains(node.produces()) || !needed.contains(node.produces())) {
                    continue;
                }
                node.requires().stream()
                        .filter(read -> !store.hasValueFor(read))
                        .forEach(read -> store.put(read, computed.get(read)));
                answer = node.evaluate(store.forNode(node)).value();
                store.put(node.produces(), answer);
            }
            return answer;
        }

        /**
         * {@code target} on {@code other} inputs: {@code target} and every slot it is computed from run again, in the run's
         * order, in a store of their own. That store can pin a slot, as the run's can, since the surcharge prices its
         * marginal relief so on any inputs (W-436); it cannot run again on other inputs, so re-entry stops at one level.
         * The run itself is untouched.
         */
        @Override
        public NodeValue recomputeOn(NodeId target, EngineInputs other) {
            return recomputeOn(target, other, IncomeProjection.ALL);
        }

        @Override
        public NodeValue recomputeOn(NodeId target, EngineInputs other, IncomeProjection projected) {
            // The runner refuses a node that requires a slot no node produces (run(...)), so a declared target always has a
            // producer here; this refuses rather than answer null if that ever changes (W-489c C3)
            ordered.stream().map(ComputationNode::produces).filter(target::equals).findFirst()
                    .orElseThrow(() -> new IllegalStateException("No node in this pipeline produces " + target
                            + ", so it cannot be recomputed on other inputs"));
            Set<NodeId> needed = ancestorsOf(target, ordered);
            Map<NodeId, NodeValue> values = new LinkedHashMap<>();
            RunRecomputation onOther = new RunRecomputation(ordered, pack, regime, other, values, withheld, projected);
            Recomputation pinningOnly = onOther::recompute;
            NodeContext store = NodeContext.forRun(pack, regime, other, pinningOnly, withheld, projected);
            NodeValue answer = null;
            for (ComputationNode node : ordered) {
                if (needed.contains(node.produces())) {
                    answer = node.evaluate(store.forNode(node)).value();
                    store.put(node.produces(), answer);
                    values.put(node.produces(), answer);
                }
            }
            return answer;
        }
    }

    /** Every slot computed, directly or through others, from {@code slot}. */
    private static Set<NodeId> dependentsOf(NodeId slot, List<ComputationNode> ordered) {
        Set<NodeId> dependents = new HashSet<>();
        for (ComputationNode node : ordered) {
            if (node.requires().stream().anyMatch(read -> read.equals(slot) || dependents.contains(read))) {
                dependents.add(node.produces());
            }
        }
        return dependents;
    }

    /** {@code slot} and every slot it is computed from. */
    private static Set<NodeId> ancestorsOf(NodeId slot, List<ComputationNode> ordered) {
        Set<NodeId> ancestors = new HashSet<>(Set.of(slot));
        for (ComputationNode node : ordered.reversed()) {
            if (ancestors.contains(node.produces())) {
                ancestors.addAll(node.requires());
            }
        }
        return ancestors;
    }

    /**
     * Put a line in its place in the whole trace.
     *
     * <p>A node emits its lines without knowing where it sits in the run, so the sequence it
     * carries is a local ordinal — every node's first line would otherwise be line 1, and
     * {@code TraceAnnotation}, which addresses a line <b>by sequence</b>, could not tell ten of
     * them apart. Only the runner knows the order, so only the runner can number. Nodes keep their
     * lines' relative order; the numbers become global.
     */
    private static TraceLine renumbered(TraceLine line, int sequence) {
        return new TraceLine(
                sequence,
                line.node(),
                line.rule(),
                line.kind(),
                line.in(),
                line.out(),
                line.limitedBy(),
                line.provenance(),
                line.reason(),
                line.headroom());
    }

    /** The pack layers that can change a number — A2 and G-11. */
    private static Map<RulePackLayer, RulePackRef> computationLayersOf(RulePack pack) {
        Map<RulePackLayer, RulePackRef> layers = new EnumMap<>(RulePackLayer.class);
        pack.layers().forEach((layer, ref) -> {
            if (layer.affectsComputation()) {
                layers.put(layer, ref);
            }
        });
        return layers;
    }
}
