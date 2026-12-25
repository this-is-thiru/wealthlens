package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.input.Assessee;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.rules.condition.AgeSubject;
import com.thiru.wealthlens.tax.engine.rules.condition.ConditionContext;
import com.thiru.wealthlens.tax.engine.rules.condition.DisabilitySeverity;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.DisallowanceSet;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleSelection;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleSet;
import com.thiru.wealthlens.tax.engine.rules.pack.SelectionGround;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.regime.DisallowanceSetId;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What one node is allowed to read.
 *
 * <h2>Scoped to the node, not to the run</h2>
 *
 * <p>{@code 15-review-findings.md} B2 makes a strong claim for this type: {@code get(NodeId)}
 * <i>"throws if the node was not declared in {@code requires()}"</i>, and <i>"that single check
 * makes an undeclared dependency a test failure rather than an ordering bug, which is what a
 * hand-kept list can never give you."</i>
 *
 * <p>B3 then sketches the runner building <b>one</b> context for the whole run and passing it to
 * every node. A shared context cannot know which node is asking, so it cannot make that check at
 * all — the property B2 sells is unimplementable as B3 draws it. So a context is <b>created per
 * node</b>, carrying that node's declarations, over a value store shared across the run:
 * {@link #forRun} once, {@link #forNode} per node.
 *
 * <p>The same discipline applies to rules. {@link #rule} refuses a {@link RuleId} in none of the rule
 * sets the node declared in {@link ComputationNode#ruleSets()} (D-252), so the mapping invariant <b>I3</b> depends on cannot
 * quietly go stale: a node that evaluates a rule it never declared would otherwise make that rule
 * look unreachable while it is being applied.
 *
 * <p>Not a record, because the value store is mutated as the run proceeds and a record would
 * promise an immutability this cannot keep.
 */
public final class NodeContext {

    private final RulePack pack;
    private final RegimeSpec regime;
    private final EngineInputs inputs;

    /** Shared across every context of one run; written by the runner, read by the nodes. */
    private final Map<NodeId, NodeValue> computed;

    /**
     * What the node this context serves declared: its slot, what it reads, the rule sets it evaluates. The run's own
     * context serves no node and declares nothing.
     */
    private record Declared(Optional<NodeId> node, Set<NodeId> requires, Set<RuleSetId> ruleSets) {

        static final Declared NOTHING = new Declared(Optional.empty(), Set.of(), Set.of());

        static Declared by(ComputationNode node) {
            return new Declared(Optional.of(node.produces()), Set.copyOf(node.requires()), Set.copyOf(node.ruleSets()));
        }
    }

    private final Declared declared;

    /** How this run recomputes a slot at another value; one that cannot says so when asked. */
    private record Reentry(Recomputation recomputation, IncomeProjection projection) { }

    private final Reentry reentry;

    /** The rules this run leaves out to measure a claim's worth (W-118 C1a); empty in an ordinary run. */
    private final Set<RuleId> withheld;

    private NodeContext(
            RulePack pack,
            RegimeSpec regime,
            EngineInputs inputs,
            Map<NodeId, NodeValue> computed,
            Declared declared,
            Reentry reentry,
            Set<RuleId> withheld) {
        this.pack = pack;
        this.regime = regime;
        this.inputs = inputs;
        this.computed = computed;
        this.declared = declared;
        this.reentry = reentry;
        this.withheld = withheld;
    }

    /**
     * The run-level context. Declares nothing, so it can read no node — only the runner holds it,
     * to {@link #put} results and to derive each node's view.
     */
    public static NodeContext forRun(RulePack pack, RegimeSpec regime, EngineInputs inputs) {
        return forRun(pack, regime, inputs, Set.of());
    }

    /** The same, leaving {@code withheld} out, as a withholding run's recomputation must (W-118 C1a). */
    public static NodeContext forRun(RulePack pack, RegimeSpec regime, EngineInputs inputs, Set<RuleId> withheld) {
        return forRun(pack, regime, inputs, (target, pinned, value) -> {
            throw new IllegalStateException("This context cannot re-enter the computation to recompute " + target
                    + "; only a pipeline run, or a NodeHarness given .recomputation(...), can");
        }, withheld);
    }

    /** The same, able to recompute a slot at another value — the runner's, and a node test's (D-086). */
    public static NodeContext forRun(RulePack pack, RegimeSpec regime, EngineInputs inputs, Recomputation recomputation) {
        return forRun(pack, regime, inputs, recomputation, Set.of());
    }

    /** The same, leaving {@code withheld} out of the run: {@link #inRegime} answers {@link RegimeVerdict.Withheld}. */
    public static NodeContext forRun(RulePack pack, RegimeSpec regime, EngineInputs inputs, Recomputation recomputation,
            Set<RuleId> withheld) {
        if (pack == null || regime == null || inputs == null || recomputation == null || withheld == null) {
            throw new IllegalArgumentException(
                    "A NodeContext needs a pack, a regime, the inputs, a recomputation and the rules withheld (an"
                            + " empty set for none); the engine fetches none of them for itself");
        }
        return forRun(pack, regime, inputs, recomputation, withheld, IncomeProjection.ALL);
    }

    /** A temporary run can omit each bucket from either head independently. */
    static NodeContext forRun(RulePack pack, RegimeSpec regime, EngineInputs inputs, Recomputation recomputation,
            Set<RuleId> withheld, IncomeProjection projection) {
        if (projection == null) {
            throw new IllegalArgumentException("A run needs its income projection");
        }
        return new NodeContext(pack, regime, inputs, new LinkedHashMap<>(), Declared.NOTHING,
                new Reentry(recomputation, projection), Set.copyOf(withheld));
    }

    /** The bucket positions this temporary run omits from each head. */
    public IncomeProjection incomeProjection() {
        return reentry.projection();
    }

    /** This node's view: the same values, restricted to what it declared. */
    public NodeContext forNode(ComputationNode node) {
        if (node == null) {
            throw new IllegalArgumentException("Cannot scope a NodeContext to a null node");
        }
        return new NodeContext(pack, regime, inputs, computed, Declared.by(node), reentry, withheld);
    }

    /** Record a node's output. The runner's call, after {@code evaluate}. */
    public void put(NodeId node, NodeValue value) {
        if (node == null || value == null) {
            throw new IllegalArgumentException("A computed node and its value are both required");
        }
        if (computed.containsKey(node)) {
            throw new IllegalStateException(
                    "Node " + node + " has already been computed in this run; a node writes its"
                            + " slot once, or the graph is not a graph");
        }
        computed.put(node, value);
    }

    /**
     * A value this node declared it requires.
     *
     * @throws IllegalStateException if the node did not declare it, or if it has not been computed
     *     yet — the second means the topological order is wrong, and both are bugs rather than
     *     conditions to tolerate
     */
    public NodeValue get(NodeId node) {
        requireDeclared(node);
        NodeValue value = computed.get(node);
        if (value == null) {
            throw new IllegalStateException(
                    "Node " + node + " was declared in requires() but has not been computed yet;"
                            + " the evaluation order does not respect this edge");
        }
        return value;
    }

    /** The same, cast to the shape this node expects. */
    public <T extends NodeValue> T get(NodeId node, Class<T> as) {
        NodeValue value = get(node);
        if (!as.isInstance(value)) {
            throw new IllegalStateException(
                    "Node " + node + " produced a " + value.getClass().getSimpleName()
                            + " but this node expected a " + as.getSimpleName());
        }
        return as.cast(value);
    }

    /**
     * A slot this node declared, as it would be had another slot it declared held {@code value} — U for
     * surcharge marginal relief (D-086). The run is not changed: the recomputation is discarded after it
     * answers.
     *
     * @throws IllegalStateException if the node did not declare both slots, or if this context cannot
     *     re-enter
     */
    public NodeValue recomputed(NodeId target, NodeId pinned, NodeValue value) {
        requireDeclared(target);
        requireDeclared(pinned);
        if (value == null) {
            throw new IllegalArgumentException("Recomputing " + target + " needs a value for " + pinned);
        }
        return reentry.recomputation().recompute(target, pinned, value);
    }

    /**
     * A slot this node declared, as the pipeline computes it on {@code other} inputs — the tax due without income that had
     * not yet arisen, for the deferment relief (W-112a). The run is not changed.
     *
     * @throws IllegalStateException if the node did not declare the slot, or if this context cannot re-run
     */
    public NodeValue recomputedOn(NodeId target, EngineInputs other) {
        requireDeclared(target);
        if (other == null) {
            throw new IllegalArgumentException("Recomputing " + target + " on other inputs needs those inputs");
        }
        return reentry.recomputation().recomputeOn(target, other);
    }

    /** Recompute an earlier slot while excluding individual bucket incomes by head. */
    public NodeValue recomputedOn(NodeId target, EngineInputs other, IncomeProjection projection) {
        requireDeclared(target);
        if (other == null || projection == null) {
            throw new IllegalArgumentException("Recomputing requires inputs and an income projection");
        }
        return reentry.recomputation().recomputeOn(target, other, projection);
    }

    private void requireDeclared(NodeId node) {
        if (!declared.requires().contains(node)) {
            throw new IllegalStateException(
                    "This node did not declare " + node + " in requires(), so it may not read it."
                            + " It declared " + declared.requires() + ". Add it to requires() -- the"
                            + " evaluation order is derived from that set, so reading outside it"
                            + " would work only by luck of ordering");
        }
    }

    /**
     * The row of an {@link RuleSelection#EXACTLY_ONE} set: the set's only row, or the one that applies here (D-252).
     *
     * @throws IllegalStateException if the node did not declare the set, the set takes another selection, or none or
     *     several of its rows apply
     */
    public RuleRow ruleOf(RuleSetId id) {
        return ruleOf(id, ItemFacts.NONE);
    }

    /**
     * The row of an {@link RuleSelection#EXACTLY_ONE} set for one item: the row whose conditions the item's facts meet
     * (W-088m2, D-253).
     *
     * @throws IllegalStateException as {@link #ruleOf(RuleSetId)}, and where no row is for the item
     */
    public RuleRow ruleOf(RuleSetId id, ItemFacts item) {
        List<RuleRow> chosen = chosen(id, RuleSelection.EXACTLY_ONE, item);
        if (chosen.isEmpty()) {
            throw new IllegalStateException("Pack " + pack.taxYear().label() + " holds no row of rule set " + id
                    + " for " + item.codes() + ", which takes exactly one");
        }
        return chosen.getFirst();
    }

    /** The id of {@link #ruleOf}'s row — what a trace line, a definition or a salary base is keyed on. */
    public RuleId ruleIdOf(RuleSetId id) {
        return ruleOf(id).id();
    }

    /** The id of the row for one item. */
    public RuleId ruleIdOf(RuleSetId id, ItemFacts item) {
        return ruleOf(id, item).id();
    }

    /** The row of an {@link RuleSelection#AT_MOST_ONE} set, where the year holds one (D-252). */
    public Optional<RuleRow> optionalRuleOf(RuleSetId id) {
        return optionalRuleOf(id, ItemFacts.NONE);
    }

    /** The row of an {@link RuleSelection#AT_MOST_ONE} set for one item, where the year holds one for it (D-253). */
    public Optional<RuleRow> optionalRuleOf(RuleSetId id, ItemFacts item) {
        return chosen(id, RuleSelection.AT_MOST_ONE, item).stream().findFirst();
    }

    /**
     * Every active rule version across all rule sets this node declared, at this run's temporal context (W-597 C2,
     * D-1432), so a node can inspect every threshold date its rule sets test without naming any date in code.
     */
    public List<RuleVersion> declaredRuleVersions() {
        return declared.ruleSets().stream()
                .map(pack::ruleSet)
                .flatMap(set -> set.members().stream())
                .map(pack::rule)
                .map(row -> row.versionAt(inputs.temporal()))
                .toList();
    }

    /**
     * Every row of an {@link RuleSelection#ALL_THAT_APPLY} set the year holds, in the set's order (D-252). The node
     * applies each the regime allows, and traces the rest as it always has.
     */
    public List<RuleRow> rulesOf(RuleSetId id) {
        return rowsOf(declared(id, RuleSelection.ALL_THAT_APPLY));
    }

    /**
     * A row of a set this node declared — for a node that reads a row it already chose, or names its id in a trace.
     *
     * @throws IllegalStateException if no set the node declared holds the row
     */
    public RuleRow rule(RuleId id) {
        boolean held = declared.ruleSets().stream()
                .map(set -> pack.ruleSets().get(set))
                .anyMatch(set -> set != null && set.members().contains(id));
        if (!held) {
            throw new IllegalStateException(
                    "This node declared no rule set holding " + id + ", so it may not evaluate it."
                            + " It declared " + declared.ruleSets() + ". Reachability (invariant I3) is"
                            + " computed from those sets, so an undeclared rule would look dead while"
                            + " being applied");
        }
        return pack.rule(id);
    }

    private RuleSet declared(RuleSetId id, RuleSelection expected) {
        if (!declared.ruleSets().contains(id)) {
            throw new IllegalStateException("This node did not declare rule set " + id + " in ruleSets(), so it may"
                    + " not evaluate it. It declared " + declared.ruleSets());
        }
        RuleSet set = pack.ruleSet(id);
        if (set.selection() != expected) {
            throw new IllegalStateException("Rule set " + id + " takes " + set.selection() + ", but the node reads it"
                    + " as " + expected + "; the pack and the node disagree on how many rows it may take");
        }
        return set;
    }

    private List<RuleRow> rowsOf(RuleSet set) {
        return set.members().stream().map(pack::rule).toList();
    }

    /**
     * The set's only row, or the one of several that applies on the set's ground; never several. A set chosen on
     * conditions tests even a lone row: its row may be for another item (D-253). A lone row of a set chosen by regime
     * is tested only for the regimes it is written for: one the regime disallows is still returned, so the node can
     * name the provision that forbids it, but one written for other regimes is not this regime's law (W-243). A withheld
     * row is chosen on the law alike in every set (W-493, D-1289): the run without a claim still has the claim's row, and
     * the node reads {@link #inRegime}'s {@link RegimeVerdict.Withheld} to write it nil — so a node given a row must ask.
     */
    private List<RuleRow> chosen(RuleSetId id, RuleSelection expected, ItemFacts item) {
        RuleSet set = declared(id, expected);
        List<RuleRow> rows = rowsOf(set);
        List<RuleRow> applying = rows.size() <= 1 && set.ground() == SelectionGround.REGIME
                ? rows.stream().filter(this::writtenForThisRegime).toList()
                : rows.stream().filter(row -> appliesHere(row, set.ground(), item)).toList();
        if (applying.size() > 1 || (applying.isEmpty() && expected == RuleSelection.EXACTLY_ONE)) {
            throw new IllegalStateException("Rule set " + id + " has " + applying.size() + " of its rows "
                    + rows.stream().map(RuleRow::id).toList() + " applying in regime " + regime.code() + " for "
                    + pack.taxYear().label() + (item.codes().isEmpty() ? "" : " to the item " + item.codes())
                    + (expected == RuleSelection.EXACTLY_ONE ? "; exactly one must" : "; at most one may"));
        }
        return applying;
    }

    private boolean writtenForThisRegime(RuleRow row) {
        return row.versionAt(inputs.temporal()).regimes().appliesIn(regime.code());
    }

    private boolean appliesHere(RuleRow row, SelectionGround ground, ItemFacts item) {
        RuleVersion version = row.versionAt(inputs.temporal());
        if (!lawVerdict(row.id(), version).applies()) {
            return false;
        }
        if (ground == SelectionGround.REGIME) {
            return true;
        }
        ConditionContext facts = conditions().about(item);
        return version.conditions().stream().allMatch(condition -> condition.holds(facts));
    }

    /**
     * What a rule's conditions are tested against, drawn from the inputs (D-072).
     *
     * <p>Residence reaches the conditions whole; each condition says which states it means ({@code IsResident},
     * {@code IsOrdinarilyResident}; W-090c1a). Every entered house property is one owned, a share counting as owning
     * it (r.164(2)(b), D-524 C2a). An individual's age is the highest reached in the tax year, an age being reached
     * the day before its anniversary ({@link TemporalContext#ageReached}), which is what "at any time during the tax
     * year" asks (S2 s.2(100)). An {@code Huf} has no age, so a condition that needs one fails loudly.
     */
    public ConditionContext conditions() {
        Assessee assessee = inputs.assessee();
        Map<AgeSubject, Integer> ages = new EnumMap<>(AgeSubject.class);
        Map<AgeSubject, DisabilitySeverity> disabilities = new EnumMap<>(AgeSubject.class);
        if (assessee instanceof Individual individual) {
            ages.put(AgeSubject.SELF, inputs.temporal().ageReached(individual.dateOfBirth()));
            individual.disability().ifPresent(severity -> disabilities.put(AgeSubject.SELF, severity));
        }
        return new ConditionContext(assessee.residence(), assessee.type(), ages, disabilities)
                .answering(AskedDeclarations.of(inputs.filing().declarations(), pack))
                .owning(inputs.entered().houseProperties().size());
    }

    /**
     * A line of this node's trace: a rule's step from {@code in} to {@code out}, under this node, with the provenance of
     * the rule's version that governs the run (D-261). The limit text, if any, is added by {@code withLimitedBy}.
     *
     * @throws IllegalStateException if this is the run's own context, which serves no node, or the node declared no
     *     set holding the rule
     */
    public TraceLine traceLine(int sequence, RuleId rule, StepKind kind, Money in, Money out) {
        NodeId node = declared.node().orElseThrow(() -> new IllegalStateException(
                "The run's own context serves no node, so it writes no trace line; a node's context does"));
        RuleVersion version = TemporallyApportionedCap.governingVersion(rule(rule), inputs.temporal());
        return TraceLine.of(sequence, node, rule, kind, MoneyValue.of(in), MoneyValue.of(out), version.provenance());
    }

    /**
     * Whether a rule applies in this regime, and why not where it does not (D-165): first whether the run withholds it
     * (W-118), then the version's own
     * {@code regimes}, then every disallowance set the regime references. The one place a node asks — a node reading
     * {@code regimes().appliesIn} itself would apply a rule the regime forbids ({@code ArchitectureTest}).
     *
     * @param rule the rule the version belongs to, which is what a set lists
     * @param version the version in force for the node's purpose
     */
    public RegimeVerdict inRegime(RuleId rule, RuleVersion version) {
        if (withheld.contains(rule)) {
            return new RegimeVerdict.Withheld();
        }
        return lawVerdict(rule, version);
    }

    /** {@link #inRegime} on the law alone: the row's regimes, then the regime's disallowances, whatever is withheld. */
    private RegimeVerdict lawVerdict(RuleId rule, RuleVersion version) {
        if (!version.regimes().appliesIn(regime.code())) {
            return new RegimeVerdict.ExcludedByRow(regime.code());
        }
        for (DisallowanceSetId id : regime.disallowances()) {
            DisallowanceSet set = pack.disallowanceSets().get(id);
            if (set == null) {
                throw new IllegalStateException("Regime " + regime.code() + " references disallowance set " + id
                        + ", which pack " + pack.taxYear().label() + " does not define (invariant I6)");
            }
            if (set.disallows(rule)) {
                return new RegimeVerdict.Disallowed(regime.code(), set);
            }
        }
        return new RegimeVerdict.Applies();
    }

    public RulePack pack() {
        return pack;
    }

    public RegimeSpec regime() {
        return regime;
    }

    public EngineInputs inputs() {
        return inputs;
    }

    /** Whether a node has been computed — for the runner, not for a node's arithmetic. */
    public boolean hasValueFor(NodeId node) {
        return computed.containsKey(node);
    }
}
