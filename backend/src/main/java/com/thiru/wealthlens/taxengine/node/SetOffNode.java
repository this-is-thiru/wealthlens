package com.thiru.wealthlens.taxengine.node;

import com.thiru.wealthlens.taxengine.input.LedgerSnapshot;
import com.thiru.wealthlens.taxengine.node.CarriedLossSetOff.CarriedLoss;
import com.thiru.wealthlens.taxengine.node.CarriedLossSetOff.CarriedLossTexts;
import com.thiru.wealthlens.taxengine.node.CarriedLossSetOff.CarriedLosses;
import com.thiru.wealthlens.taxengine.node.CarriedLossSetOff.Portion;
import com.thiru.wealthlens.taxengine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.taxengine.pipeline.ComputationNode;
import com.thiru.wealthlens.taxengine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.taxengine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.taxengine.pipeline.IndexedGain;
import com.thiru.wealthlens.taxengine.pipeline.LossesAcrossYears;
import com.thiru.wealthlens.taxengine.pipeline.MoneyValue;
import com.thiru.wealthlens.taxengine.pipeline.NodeContext;
import com.thiru.wealthlens.taxengine.pipeline.NodeResult;
import com.thiru.wealthlens.taxengine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.taxengine.pipeline.RegimeVerdict;
import com.thiru.wealthlens.taxengine.pipeline.SetOffRows;
import com.thiru.wealthlens.taxengine.rules.cap.CapContext;
import com.thiru.wealthlens.taxengine.rules.cap.CapResult;
import com.thiru.wealthlens.taxengine.rules.condition.HeadCode;
import com.thiru.wealthlens.taxengine.rules.definition.AbsorptionOrder;
import com.thiru.wealthlens.taxengine.rules.definition.CapitalGainsAbsorptionOrder;
import com.thiru.wealthlens.taxengine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.taxengine.rules.definition.LossCarryForward;
import com.thiru.wealthlens.taxengine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.taxengine.rules.generated.NodeIds;
import com.thiru.wealthlens.taxengine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.taxengine.rules.id.BaseId;
import com.thiru.wealthlens.taxengine.rules.id.NodeId;
import com.thiru.wealthlens.taxengine.rules.id.RuleId;
import com.thiru.wealthlens.taxengine.rules.id.RuleSetId;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.taxengine.rules.reason.Reason;
import com.thiru.wealthlens.taxengine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.taxengine.rules.reason.ReasonFact;
import com.thiru.wealthlens.taxengine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.trace.StepKind;
import com.thiru.wealthlens.taxengine.trace.TraceLine;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Income under the heads after a head's loss is set off against the others in the year (S2 s.109; 1961 s.71;
 * {@code DR 01} R18; D-217).
 *
 * <p>Each head's loss, taken in the order the assessee elected or else the declared {@link AbsorptionOrder}, is
 * absorbed by the other heads in that order —
 * a house-property loss only up to the {@code SETOFF-HOUSE-PROPERTY} limit, and not at all where the regime forbids it
 * (S2 s.202(2)(b)(ii); 1961 s.115BAC(2)(ii)(b)). Every set-off is a line naming the order, which neither Act
 * prescribes and the assessee may choose (D-221; {@code SetOffOrderElection} prices it). What is not set off is a MEASURE line: a house-property loss carried forward (W-081b) or, in the
 * new regime, deemed given full effect to and gone (S2 s.202(3)); a loss under other sources, which no provision
 * carries. Capital gains absorb a loss part by part, in {@code SETOFF-WITHIN-CAPITAL-GAINS}'s order (S2 s.109(1); 1961
 * s.71(2); D-243), and lend none: their own loss stays in their head ({@link CapitalGainsNode}). The value is the heads'
 * income after set-off — what gross total income adds up — with each capital-gains part, which is taxed on its own
 * basis.
 *
 * <p>Then the losses carried in from earlier years ({@link LedgerSnapshot}), each ledger stated as portions and set off
 * by {@link CarriedLossSetOff} under its row's span, head and return condition (D-263). First the house-property loss,
 * against what house-property income is left, the part attributable to a deduction the new regime disallows before the
 * rest — after this year's set-off, as the return computes it (ITR-2 Schedule BFLA), and otherwise a declared default,
 * the Acts prescribing none (D-221); in the new regime that part is deemed given full effect to (S2 s.202(2)(b)(i),
 * (3)) (S2 s.110; 1961 s.71B; D-218). Last, the capital losses, term by term (S2 s.111; 1961 s.74; D-247).
 *
 * <p>Beside the heads it publishes each head's loss brought forward and left to carry forward ({@link LossesAcrossYears};
 * W-090c1b2, D-528), the amounts the MEASURE lines explain.
 */
public final class SetOffNode implements ComputationNode {

    private static final BaseId LOSS = new BaseId("LOSS");

    /**
     * The order the heads absorb a loss in this run, and whether the assessee elected it — said on every line — with
     * the order the capital-gains parts absorb it in.
     */
    private record OrderInUse(AbsorptionOrder order, String basis, CapitalGainsAbsorptionOrder capitalGainsOrder) {
    }

    @Override
    public NodeId produces() {
        return NodeIds.SETOFF;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of(NodeIds.SALARY_INCOME, NodeIds.HOUSEPROPERTY_INCOME, NodeIds.OTHERSOURCES_INCOME,
                NodeIds.CAPITALGAINS_INCOME, NodeIds.BUSINESS_INCOME);
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(RuleSetIds.RS_SETOFF_ACROSS_HEADS, RuleSetIds.RS_SETOFF_HOUSE_PROPERTY, RuleSetIds.RS_SETOFF_CARRIED_HOUSE_PROPERTY,
                RuleSetIds.RS_SETOFF_CARRIED_DISALLOWED_PART, RuleSetIds.RS_SETOFF_WITHIN_CAPITAL_GAINS,
                RuleSetIds.RS_SETOFF_CARRIED_CAPITAL_GAINS, RuleSetIds.RS_SETOFF_CARRIED_SPECULATION, DeclaredCapitalGainsParts.PARTS);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        TemporalContext t = ctx.inputs().temporal();
        Map<HeadCode, Money> heads = new EnumMap<>(HeadCode.class);
        heads.put(HeadCode.SALARIES, ctx.get(NodeIds.SALARY_INCOME, MoneyValue.class).asMoney());
        heads.put(HeadCode.HOUSE_PROPERTY, ctx.get(NodeIds.HOUSEPROPERTY_INCOME, HousePropertyHead.class).total());
        heads.put(HeadCode.OTHER_SOURCES, ctx.get(NodeIds.OTHERSOURCES_INCOME, OtherSourcesHead.class).total());
        CapitalGainsHead capitalGains = ctx.get(NodeIds.CAPITALGAINS_INCOME, CapitalGainsHead.class);
        Map<CapitalGainsPart, Money> parts = new HashMap<>(capitalGains.parts());
        Map<CapitalGainsPart, List<IndexedGain>> indexedGains = new HashMap<>(capitalGains.indexedGains());
        heads.put(HeadCode.CAPITAL_GAINS, capitalGains.total());
        if (hasBusinessHead(ctx)) {
            heads.put(HeadCode.BUSINESS_OR_PROFESSION, ctx.get(NodeIds.BUSINESS_INCOME, MoneyValue.class).asMoney());
        }
        AbsorptionOrder declared = among(heads.keySet(), RuleDefinitions.require(
                version(ctx, t, ctx.ruleIdOf(RuleSetIds.RS_SETOFF_ACROSS_HEADS)).definition(),
                AbsorptionOrder.class, ctx.ruleIdOf(RuleSetIds.RS_SETOFF_ACROSS_HEADS)));
        Optional<List<HeadCode>> elected = ctx.inputs().entered().absorptionOrder();
        elected.ifPresent(stated -> requireSameHeads(stated, declared));
        OrderInUse order = new OrderInUse(elected.map(AbsorptionOrder::new).orElse(declared), elected.isPresent()
                ? "elected (S2 s.109(1); 1961 s.71; D-221)"
                : "the declared default: the Act prescribes none and none was elected (D-221)",
                RuleDefinitions.require(version(ctx, t, ctx.ruleIdOf(RuleSetIds.RS_SETOFF_WITHIN_CAPITAL_GAINS)).definition(),
                        CapitalGainsAbsorptionOrder.class, ctx.ruleIdOf(RuleSetIds.RS_SETOFF_WITHIN_CAPITAL_GAINS)));
        Map<HeadCode, Money> income = new EnumMap<>(HeadCode.class);
        heads.forEach((head, amount) -> income.put(head, Money.max(amount, Money.ZERO)));
        List<TraceLine> lines = new ArrayList<>();
        Map<HeadCode, Money> incomeBefore = new EnumMap<>(income);
        Map<CapitalGainsPart, Money> partsBefore = new HashMap<>(parts);
        SetOffContext run = new SetOffContext(ctx, order, income,
                new CapitalGainsAbsorption(order.capitalGainsOrder(), parts, indexedGains), lines, new EnumMap<>(HeadCode.class));
        Map<HeadCode, Money> currentYearLoss = new EnumMap<>(HeadCode.class);
        Map<HeadCode, Money> currentYearLossLeft = new EnumMap<>(HeadCode.class);
        Map<HeadCode, Money> broughtForward = nilUnder(heads.keySet());
        Map<HeadCode, Money> toCarryForward = nilUnder(heads.keySet());
        Map<HeadCode, Money> lapsed = nilUnder(heads.keySet());
        leaveTheYear(ctx, HeadCode.CAPITAL_GAINS, capitalGains.shortTermLossLeft().plus(capitalGains.longTermLossLeft()), toCarryForward, lapsed);
        for (HeadCode lossHead : order.order().heads()) {
            Money loss = Money.ZERO.minus(heads.getOrDefault(lossHead, Money.ZERO));
            if (loss.isGreaterThan(Money.ZERO)) {
                Money left = setOff(run, lossHead, loss);
                currentYearLoss.put(lossHead, loss);
                currentYearLossLeft.put(lossHead, left);
                leaveTheYear(ctx, lossHead, left, toCarryForward, lapsed);
            }
        }
        Map<HeadCode, Money> incomeAfterCurrentYear = new EnumMap<>(income);
        Map<CapitalGainsPart, Money> partsAfterCurrentYear = new HashMap<>(parts);
        for (CarriedLosses ledger : List.of(carriedHousePropertyLosses(ctx, t), carriedCapitalLosses(ctx, t,
                order.capitalGainsOrder(), DeclaredCapitalGainsParts.of(ctx)), carriedSpeculationLosses(ctx, t))) {
            CarriedLossSetOff.LedgerTotals totals = CarriedLossSetOff.apply(ctx, ledger, income, run.parts(), lines);
            broughtForward.merge(ledger.carry().absorbedBy(), totals.broughtForward(), Money::plus);
            toCarryForward.merge(ledger.carry().absorbedBy(), totals.stillCarried(), Money::plus);
        }
        Money total = income.values().stream().reduce(Money.ZERO, Money::plus);
        return new NodeResult(new HeadsAfterSetOff(total, parts, indexedGains,
                new LossesAcrossYears(broughtForward, toCarryForward, lapsed),
                rows(run, new Snapshot(incomeBefore, partsBefore), new Snapshot(incomeAfterCurrentYear, partsAfterCurrentYear),
                        new Snapshot(income, parts), currentYearLoss, currentYearLossLeft)), lines);
    }

    /** The year's loss left under a head, to carry forward or, on a late return, lapsed where its row needs one filed in time (W-630). */
    private static void leaveTheYear(NodeContext ctx, HeadCode lossHead, Money left, Map<HeadCode, Money> toCarryForward,
            Map<HeadCode, Money> lapsed) {
        boolean ends = left.isGreaterThan(Money.ZERO) && carriedBy(lossHead)
                .flatMap(row -> LossOfTheYear.lapsed(ctx, row, left, 1)).isPresent();
        (ends ? lapsed : toCarryForward).merge(lossHead, left, Money::plus);
    }

    /** The row that carries a head's loss of the year; none for other sources, whose loss nothing carries. */
    private static Optional<RuleSetId> carriedBy(HeadCode lossHead) {
        return switch (lossHead) {
            case HOUSE_PROPERTY -> Optional.of(RuleSetIds.RS_SETOFF_CARRIED_HOUSE_PROPERTY);
            case CAPITAL_GAINS -> Optional.of(RuleSetIds.RS_SETOFF_CARRIED_CAPITAL_GAINS);
            case BUSINESS_OR_PROFESSION -> Optional.of(RuleSetIds.RS_SETOFF_CARRIED_SPECULATION);
            case SALARIES, OTHER_SOURCES -> Optional.empty();
        };
    }

    private static Map<HeadCode, Money> nilUnder(Set<HeadCode> heads) {
        Map<HeadCode, Money> nil = new EnumMap<>(HeadCode.class);
        heads.forEach(head -> nil.put(head, Money.ZERO));
        return nil;
    }

    /**
     * One head's loss: what may be set off, set off against the others in order, and what is left. Returns what is
     * carried forward — a house-property loss's rest, where the regime allows its set-off, and the whole of an intraday loss,
     * which no other head may take; otherwise nil.
     */
    private static Money setOff(SetOffContext run, HeadCode lossHead, Money loss) {
        NodeContext ctx = run.ctx();
        TemporalContext t = ctx.inputs().temporal();
        List<TraceLine> lines = run.lines();
        if (lossHead == HeadCode.BUSINESS_OR_PROFESSION) {
            RuleSetId carriedBy = RuleSetIds.RS_SETOFF_CARRIED_SPECULATION;
            lines.add(LossOfTheYear.lapsed(ctx, carriedBy, loss, lines.size() + 1).orElseGet(() -> ctx
                    .traceLine(lines.size() + 1, ctx.ruleIdOf(carriedBy), StepKind.MEASURE, loss, loss)
                    .withLimitedBy("intraday loss kept from every other head: carried forward against intraday profit (S2 s.113; 1961 s.73)")
                    .withReason(new Reason(ReasonCodes.LOSS_CARRIED_FORWARD_SPECULATION, Map.of()))));
            return loss;
        }
        boolean houseProperty = lossHead == HeadCode.HOUSE_PROPERTY;
        RuleId row = houseProperty ? ctx.ruleIdOf(RuleSetIds.RS_SETOFF_HOUSE_PROPERTY) : ctx.ruleIdOf(RuleSetIds.RS_SETOFF_ACROSS_HEADS);
        RuleVersion version = version(ctx, t, row);
        RegimeVerdict verdict = ctx.inRegime(row, version);
        if (!verdict.applies()) {
            lines.add(ctx.traceLine(lines.size() + 1, row, StepKind.SET_OFF, loss, Money.ZERO)
                    .withRegimeVerdict(verdict));
            lines.add(ctx.traceLine(lines.size() + 1, row, StepKind.MEASURE, loss, loss)
                    .withLimitedBy("deemed to have been given"
                    + " full effect to, and not carried forward (S2 s.202(3); 1961 s.115BAC(3)): " + verdict.whyNot())
                    .withReason(new Reason(ReasonCodes.LOSS_DEEMED_GIVEN_EFFECT, Map.of("regime", new ReasonFact.RegimeFact(ctx.regime().code())))));
            return Money.ZERO;
        }
        Money allowed = loss;
        if (houseProperty) {
            CapResult limit = TemporallyApportionedCap.apply(ctx.rule(row), t, CapContext.of(LOSS, loss));
            allowed = limit.value();
            lines.add(ctx.traceLine(lines.size() + 1, row, StepKind.MEASURE, loss, allowed)
                    .withCapResult(limit));
        }
        Money setOff = absorb(run, lossHead, allowed, row);
        Money left = loss.minus(setOff);
        if (left.isGreaterThan(Money.ZERO)) {
            lines.add(ctx.traceLine(lines.size() + 1, row, StepKind.MEASURE, loss, left).withLimitedBy(houseProperty
                    ? "not set off: carried forward against income from house property (S2 s.110; 1961 s.71B) — W-081b"
                    : "not set off, and not carried forward: S2 ss.110–115 carry no loss under other sources")
                    .withReason(new Reason(houseProperty ? ReasonCodes.LOSS_CARRIED_FORWARD_HOUSE_PROPERTY
                            : ReasonCodes.LOSS_NOT_CARRIED_FORWARD, Map.of())));
        }
        return houseProperty ? left : Money.ZERO;
    }

    /**
     * What one run's set-offs share: the order in use, and the heads' income and capital-gains parts, both lowered in
     * place as each loss is absorbed, with the lines written so far (D-263).
     */
    private record SetOffContext(NodeContext ctx, OrderInUse order, Map<HeadCode, Money> income,
            CapitalGainsAbsorption parts, List<TraceLine> lines, Map<HeadCode, Map<String, Money>> takenBy) {

        /** Records what the loss took from the part, and returns its line. */
        TraceLine tookAndTraced(HeadCode lossHead, CapitalGainsPart part, Money taken, TraceLine line) {
            took(lossHead, part.value(), taken);
            return line;
        }

        /** What a head's loss took from a row — a head by its name, a part by its code (W-093a, D-658). */
        void took(HeadCode lossHead, String row, Money taken) {
            takenBy.computeIfAbsent(lossHead, head -> new HashMap<>()).merge(row, taken, Money::plus);
        }
    }

    /** Each head's income and each part's gain at one point of set-off. */
    private record Snapshot(Map<HeadCode, Money> heads, Map<CapitalGainsPart, Money> parts) {
        Money of(String row) {
            return heads.entrySet().stream().filter(entry -> entry.getKey().name().equals(row)).map(Map.Entry::getValue)
                    .findFirst().orElseGet(() -> parts.getOrDefault(new CapitalGainsPart(row), Money.ZERO));
        }
    }

    /**
     * Schedule CYLA's and BFLA's rows (W-093a Q4a, D-658): every head but capital gains, and every capital-gains part,
     * each with what the year's losses and the brought-forward losses took from it.
     */
    private static SetOffRows rows(SetOffContext run, Snapshot before, Snapshot afterCurrentYear, Snapshot after,
            Map<HeadCode, Money> currentYearLoss, Map<HeadCode, Money> currentYearLossLeft) {
        List<String> names = new ArrayList<>();
        before.heads().keySet().stream().filter(head -> head != HeadCode.CAPITAL_GAINS).map(HeadCode::name).forEach(names::add);
        before.parts().keySet().stream().map(CapitalGainsPart::value).sorted().forEach(names::add);
        List<SetOffRows.Row> rows = new ArrayList<>();
        for (String name : names) {
            Money remaining = afterCurrentYear.of(name);
            rows.add(new SetOffRows.Row(name, before.of(name), takenBy(run, HeadCode.HOUSE_PROPERTY, name),
                    takenBy(run, HeadCode.OTHER_SOURCES, name), remaining, remaining.minus(after.of(name)), after.of(name)));
        }
        return new SetOffRows(rows, currentYearLoss, currentYearLossLeft);
    }

    private static Money takenBy(SetOffContext run, HeadCode lossHead, String row) {
        return run.takenBy().getOrDefault(lossHead, Map.of()).getOrDefault(row, Money.ZERO);
    }

    /** The other heads absorb up to {@code allowed} of the loss, in order; returns how much they took. */
    private static Money absorb(SetOffContext run, HeadCode lossHead, Money allowed, RuleId row) {
        OrderInUse order = run.order();
        List<TraceLine> lines = run.lines();
        Money remaining = allowed;
        for (HeadCode head : order.order().heads()) {
            Money available = run.income().getOrDefault(head, Money.ZERO);
            if (head == lossHead || !remaining.isGreaterThan(Money.ZERO) || !available.isGreaterThan(Money.ZERO)) {
                continue;
            }
            Money taken = head == HeadCode.CAPITAL_GAINS
                    ? absorbCapitalGains(run, lossHead, remaining, row)
                    : Money.min(remaining, available);
            run.income().put(head, available.minus(taken));
            remaining = remaining.minus(taken);
            if (head != HeadCode.CAPITAL_GAINS) {
                run.took(lossHead, head.name(), taken);
                lines.add(run.ctx().traceLine(lines.size() + 1, row, StepKind.SET_OFF, available, taken)
                        .withLimitedBy(lossHead
                        + " loss against " + head + "; order " + order.order().heads() + ", " + order.basis())
                        .withReason(new Reason(ReasonCodes.LOSS_SET_OFF_AGAINST_HEAD, Map.of(
                                "loss", new ReasonFact.HeadFact(lossHead), "against", new ReasonFact.HeadFact(head)))));
            }
        }
        return allowed.minus(remaining);
    }

    /** The capital-gains parts absorb up to {@code loss}, in their order, a line each; returns how much they took. */
    private static Money absorbCapitalGains(SetOffContext run, HeadCode lossHead, Money loss, RuleId row) {
        OrderInUse order = run.order();
        return run.parts().absorb(loss, part -> true, run.lines(), (sequence, part, available, taken) -> run.tookAndTraced(
                lossHead, part, taken, run.ctx().traceLine(sequence, row, StepKind.SET_OFF, available, taken)).withLimitedBy(lossHead
                        + " loss against CAPITAL_GAINS " + part + "; order " + order.order().heads() + ", "
                        + order.basis() + "; within capital gains " + order.capitalGainsOrder().parts()
                        + ", the declared default (OQ-32)")
                .withReason(new Reason(ReasonCodes.LOSS_SET_OFF_AGAINST_PART, Map.of(
                        "loss", new ReasonFact.HeadFact(lossHead), "part", new ReasonFact.PartFact(part)))));
    }

    /**
     * The house-property ledger's losses: the part attributable to a deduction the new regime disallows, under its own
     * row, before the rest (S2 s.110; 1961 s.71B). The ledger states no return fact, neither Act asking one (D-263).
     */
    private static CarriedLosses carriedHousePropertyLosses(NodeContext ctx, TemporalContext t) {
        RuleId row = ctx.ruleIdOf(RuleSetIds.RS_SETOFF_CARRIED_HOUSE_PROPERTY);
        LossCarryForward carry = RuleDefinitions.require(version(ctx, t, row).definition(), LossCarryForward.class, row);
        if (carry.absorbedBy() == HeadCode.CAPITAL_GAINS) {
            throw new IllegalArgumentException(row + " carries a loss against CAPITAL_GAINS, but the house-property loss"
                    + " is set off against one head's income, not the capital-gains parts; the row is a pack defect"
                    + " (D-263)");
        }
        RuleId attributableRow = ctx.ruleIdOf(RuleSetIds.RS_SETOFF_CARRIED_DISALLOWED_PART);
        List<CarriedLoss> years = new ArrayList<>();
        ctx.inputs().ledgers().housePropertyLossCarriedForward().forEach((arose, carried) -> {
            Money remaining = carried.loss().minus(carried.absorbedSince());
            Money attributable = Money.max(carried.attributableToNewRegimeDisallowance().minus(carried.absorbedSince()),
                    Money.ZERO);
            Function<String, String> text = absorber -> "loss of " + arose.label() + " against " + absorber
                    + "; order: this year's set-off first (ITR-2 Schedule BFLA), then the oldest year, the attributable"
                    + " part first — the declared default, the Acts prescribing none (D-221)";
            years.add(new CarriedLoss(arose, Optional.empty(), List.of(
                    new Portion(attributable, attributableRow, part -> true, text),
                    new Portion(remaining.minus(attributable), row, part -> true, text))));
        });
        return new CarriedLosses(row, carry, new CarriedLossTexts("house-property loss", "S2 s.110(2); 1961 s.71B",
                "S2 s.110; 1961 s.71B", Optional.empty()), years);
    }

    /**
     * The capital-loss ledger's losses: the long-term loss, which only the parts {@code declared} lets it reach may
     * take, before the short-term, each against the parts in {@code order} (S2 s.111, s.121, s.536(2)(n); 1961 s.74,
     * s.80; D-247, D-309).
     */
    private static CarriedLosses carriedCapitalLosses(NodeContext ctx, TemporalContext t,
            CapitalGainsAbsorptionOrder order, DeclaredCapitalGainsParts declared) {
        RuleId row = ctx.ruleIdOf(RuleSetIds.RS_SETOFF_CARRIED_CAPITAL_GAINS);
        LossCarryForward carry = RuleDefinitions.require(version(ctx, t, row).definition(), LossCarryForward.class, row);
        if (carry.absorbedBy() != HeadCode.CAPITAL_GAINS) {
            throw new IllegalArgumentException(row + " carries a capital loss against " + carry.absorbedBy()
                    + ", but this set-off works on the capital-gains parts; the row is a pack defect (D-263)");
        }
        List<CarriedLoss> years = new ArrayList<>();
        ctx.inputs().ledgers().capitalLossCarriedForward().forEach((arose, carried) -> years.add(new CarriedLoss(arose,
                Optional.of(carried.determinedInReturnFiledInTime()), List.of(
                        new Portion(carried.longTermRemaining(), row, declared::canAbsorbLongTermLoss,
                                capitalLossText("long", arose, order)),
                        new Portion(carried.shortTermRemaining(), row, part -> true,
                                capitalLossText("short", arose, order))))));
        return new CarriedLosses(row, carry, new CarriedLossTexts("capital loss",
                "S2 s.111(2), s.536(2)(n); 1961 s.74(2)", "S2 s.111(1)(b); 1961 s.74(1)(c)",
                Optional.of("S2 s.121; 1961 s.80")), years);
    }

    /** The ledger's losses from intraday trades, which only the business head's intraday profit may take (S2 s.113; 1961 s.73; W-620). */
    private static CarriedLosses carriedSpeculationLosses(NodeContext ctx, TemporalContext t) {
        RuleId row = ctx.ruleIdOf(RuleSetIds.RS_SETOFF_CARRIED_SPECULATION);
        LossCarryForward carry = RuleDefinitions.require(version(ctx, t, row).definition(), LossCarryForward.class, row);
        List<CarriedLoss> years = new ArrayList<>();
        ctx.inputs().ledgers().speculationLossCarriedForward().forEach((arose, carried) -> years.add(new CarriedLoss(arose,
                Optional.of(carried.determinedInReturnFiledInTime()), List.of(new Portion(carried.remaining(), row, part -> true,
                        absorber -> "intraday loss of " + arose.label() + " against " + absorber + "; order: this year's set-off first,"
                                + " then the oldest year — the declared default, the Acts prescribing none (D-1554)")))));
        return new CarriedLosses(row, carry, new CarriedLossTexts("intraday loss", "S2 s.113(3); 1961 s.73(4)",
                "S2 s.113(2); 1961 s.73(2)", Optional.of("S2 s.121; 1961 s.80")), years);
    }

    private static Function<String, String> capitalLossText(String term, TaxYearId arose,
            CapitalGainsAbsorptionOrder order) {
        return part -> term + "-term loss of " + arose.label() + " against " + part + "; order: this year's set-off"
                + " first, then the oldest year, its long-term loss first, the parts " + order.parts() + " — the"
                + " declared default, the Acts prescribing none (D-247)";
    }

    /** Whether the year has the business head: only intraday share trades bring it in (W-448). */
    public static boolean hasBusinessHead(NodeContext ctx) {
        return !ctx.inputs().capitalGains().intradayTrades().isEmpty();
    }

    /** The declared order without a head the year does not have, so a year with no business is set off, and elects, as before. */
    private static AbsorptionOrder among(Set<HeadCode> heads, AbsorptionOrder declared) {
        return new AbsorptionOrder(declared.heads().stream().filter(heads::contains).toList());
    }

    /** Refuses an elected order that leaves out a head or adds one: every head's loss is taken in the order. */
    private static void requireSameHeads(List<HeadCode> elected, AbsorptionOrder declared) {
        if (!Set.copyOf(elected).equals(Set.copyOf(declared.heads()))) {
            throw new IllegalArgumentException("The elected absorption order " + elected + " must name the heads "
                    + declared.heads() + ", each once, in the order the assessee chooses");
        }
    }

    private static RuleVersion version(NodeContext ctx, TemporalContext t, RuleId row) {
        return TemporallyApportionedCap.governingVersion(ctx.rule(row), t);
    }

}
