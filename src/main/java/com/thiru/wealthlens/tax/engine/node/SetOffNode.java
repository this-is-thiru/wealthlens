package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.UnusedCapitalLoss;
import com.thiru.wealthlens.tax.engine.node.CarriedLossSetOff.CarriedLoss;
import com.thiru.wealthlens.tax.engine.node.CarriedLossSetOff.CarriedLossTexts;
import com.thiru.wealthlens.tax.engine.node.CarriedLossSetOff.CarriedLosses;
import com.thiru.wealthlens.tax.engine.node.CarriedLossSetOff.Portion;
import com.thiru.wealthlens.tax.engine.pipeline.BusinessHead;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.tax.engine.pipeline.IndexedGain;
import com.thiru.wealthlens.tax.engine.pipeline.LossesAcrossYears;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.RegimeVerdict;
import com.thiru.wealthlens.tax.engine.pipeline.SetOffRows;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapResult;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.definition.AbsorptionOrder;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsAbsorptionOrder;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.LossCarryForward;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.ReasonCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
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
 * <p>The business head is set off in two parts ({@link BusinessHead}, W-622a). A speculation loss meets no other income and is
 * carried on its own (S2 s.113; 1961 s.73). Any other business's loss meets the speculation profit first, within the head (S2
 * s.108(1); 1961 s.70(1)), then the heads {@code SETOFF-BUSINESS} lets it reach, never salaries (S2 s.109(1)(a); 1961
 * s.71(2A)), and the rest is carried forward (S2 s.112; 1961 s.72).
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
                RuleSetIds.RS_SETOFF_CARRIED_CAPITAL_GAINS, RuleSetIds.RS_SETOFF_CARRIED_SPECULATION, RuleSetIds.RS_SETOFF_BUSINESS,
                RuleSetIds.RS_SETOFF_CARRIED_BUSINESS, DeclaredCapitalGainsParts.PARTS);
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
        List<TraceLine> lines = new ArrayList<>();
        BusinessHead businessHead = withinTheHead(ctx, ctx.get(NodeIds.BUSINESS_INCOME, BusinessHead.class), lines);
        BusinessProfits business = new BusinessProfits(businessHead);
        if (hasBusinessHead(ctx)) {
            heads.put(HeadCode.BUSINESS_OR_PROFESSION, business.total());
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
        Snapshot before = Snapshot.capture(income, parts, business);
        SetOffContext run = new SetOffContext(ctx, order, income,
                new CapitalGainsAbsorption(order.capitalGainsOrder(), parts, indexedGains), business, lines, new EnumMap<>(HeadCode.class));
        YearLosses losses = new YearLosses(new EnumMap<>(HeadCode.class), new EnumMap<>(HeadCode.class), nilUnder(heads.keySet()),
                nilUnder(heads.keySet()));
        leaveTheYear(ctx, HeadCode.CAPITAL_GAINS, Optional.of(RuleSetIds.RS_SETOFF_CARRIED_CAPITAL_GAINS),
                capitalGains.shortTermLossLeft().plus(capitalGains.longTermLossLeft()), losses);
        for (HeadCode lossHead : order.order().heads()) {
            if (lossHead == HeadCode.BUSINESS_OR_PROFESSION) {
                setOffBusinessLosses(run, businessHead, losses);
            } else {
                setOffHeadLoss(run, lossHead, Money.ZERO.minus(heads.getOrDefault(lossHead, Money.ZERO)), losses);
            }
        }
        Map<HeadCode, Money> broughtForward = nilUnder(heads.keySet());
        Snapshot afterCurrentYear = Snapshot.capture(income, parts, business);
        List<UnusedCapitalLoss> capitalLosses = new ArrayList<>();
        for (CarriedLosses ledger : List.of(carriedHousePropertyLosses(ctx, t), carriedCapitalLosses(ctx, t,
                order.capitalGainsOrder(), DeclaredCapitalGainsParts.of(ctx)), carriedSpeculationLosses(ctx, t), carriedBusinessLosses(ctx, t))) {
            CarriedLossSetOff.LedgerTotals totals = CarriedLossSetOff.apply(ctx, ledger, income, run.parts(), business, lines);
            broughtForward.merge(ledger.carry().absorbedBy(), totals.broughtForward(), Money::plus);
            losses.toCarryForward().merge(ledger.carry().absorbedBy(), totals.stillCarried(), Money::plus);
            if (ledger.carry().absorbedBy() == HeadCode.CAPITAL_GAINS) {
                capitalLosses.addAll(unusedCapitalLosses(ctx.inputs().taxYear(), ledger.carry(), totals.left(), capitalGains,
                        losses.lapsed().get(HeadCode.CAPITAL_GAINS)));
            }
        }
        Money total = income.values().stream().reduce(Money.ZERO, Money::plus);
        return new NodeResult(new HeadsAfterSetOff(total, parts, indexedGains,
                new LossesAcrossYears(broughtForward, losses.toCarryForward(), losses.lapsed(), capitalLosses),
                rows(run, before, afterCurrentYear, Snapshot.capture(income, parts, business), losses)), lines);
    }

    /** The capital losses a later year may still use: what is left of each carried one, and this year's own unless a late return ended it. */
    private static List<UnusedCapitalLoss> unusedCapitalLosses(TaxYearId thisYear, LossCarryForward carry,
            List<CarriedLossSetOff.YearLeft> carried, CapitalGainsHead head, Money lapsed) {
        List<UnusedCapitalLoss> unused = new ArrayList<>();
        // The ledger states the long-term portion first (carriedCapitalLosses)
        carried.forEach(year -> unused.add(unused(year.arose(), carry, year.byPortion().get(1), year.byPortion().get(0))));
        if (!lapsed.isGreaterThan(Money.ZERO)) {
            unused.add(unused(thisYear, carry, head.shortTermLossLeft(), head.longTermLossLeft()));
        }
        return unused.stream().filter(loss -> loss.shortTerm().plus(loss.longTerm()).isGreaterThan(Money.ZERO))
                .filter(loss -> loss.lastUsableIn().startYear() > thisYear.startYear()).toList();
    }

    private static UnusedCapitalLoss unused(TaxYearId arose, LossCarryForward carry, Money shortTerm, Money longTerm) {
        return new UnusedCapitalLoss(arose, shortTerm, longTerm, TaxYearId.of(arose.startYear() + carry.span().succeedingYears()));
    }

    /**
     * The year's losses as they are set off, by head, the business head's two together.
     *
     * @param arisen the loss before it met another head
     * @param left what no other head took
     * @param toCarryForward what of that is carried forward
     * @param lapsed what of that a late return ends (W-630)
     */
    private record YearLosses(Map<HeadCode, Money> arisen, Map<HeadCode, Money> left, Map<HeadCode, Money> toCarryForward,
            Map<HeadCode, Money> lapsed) {
    }

    /**
     * The business head after its own set-off: a loss of any other business is met first by the speculation profit, both being
     * sources under one head (S2 s.108(1); 1961 s.70(1)). A speculation loss is not set off here: S2 s.113 and 1961 s.73 bar it.
     */
    private static BusinessHead withinTheHead(NodeContext ctx, BusinessHead head, List<TraceLine> lines) {
        Money taken = Money.min(Money.max(Money.ZERO.minus(head.otherBusiness()), Money.ZERO), Money.max(head.speculation(), Money.ZERO));
        if (!taken.isGreaterThan(Money.ZERO)) {
            return head;
        }
        lines.add(ctx.traceLine(lines.size() + 1, ctx.ruleIdOf(RuleSetIds.RS_SETOFF_BUSINESS), StepKind.SET_OFF, head.speculation(), taken)
                .withLimitedBy("futures and options loss against intraday profit, within the business head before any other head"
                        + " (S2 s.108(1); 1961 s.70(1))")
                .withReason(new Reason(ReasonCodes.BUSINESS_LOSS_AGAINST_INTRADAY_PROFIT, Map.of())));
        return new BusinessHead(head.speculation().minus(taken), head.otherBusiness().plus(taken));
    }

    /** The year's two business losses, each under its own rows: the speculation loss kept apart, any other set off across the heads. */
    private static void setOffBusinessLosses(SetOffContext run, BusinessHead head, YearLosses losses) {
        Money speculationLoss = Money.max(Money.ZERO.minus(head.speculation()), Money.ZERO);
        Money otherLoss = Money.max(Money.ZERO.minus(head.otherBusiness()), Money.ZERO);
        if (speculationLoss.isGreaterThan(Money.ZERO)) {
            keepSpeculationLoss(run, speculationLoss);
            addLoss(run.ctx(), HeadCode.BUSINESS_OR_PROFESSION, Optional.of(RuleSetIds.RS_SETOFF_CARRIED_SPECULATION), speculationLoss,
                    speculationLoss, losses);
        }
        if (otherLoss.isGreaterThan(Money.ZERO)) {
            addLoss(run.ctx(), HeadCode.BUSINESS_OR_PROFESSION, Optional.of(RuleSetIds.RS_SETOFF_CARRIED_BUSINESS), otherLoss,
                    setOff(run, HeadCode.BUSINESS_OR_PROFESSION, otherLoss), losses);
        }
    }

    private static void setOffHeadLoss(SetOffContext run, HeadCode lossHead, Money loss, YearLosses losses) {
        if (loss.isGreaterThan(Money.ZERO)) {
            Optional<RuleSetId> carriedBy = lossHead == HeadCode.HOUSE_PROPERTY
                    ? Optional.of(RuleSetIds.RS_SETOFF_CARRIED_HOUSE_PROPERTY) : Optional.empty();
            addLoss(run.ctx(), lossHead, carriedBy, loss, setOff(run, lossHead, loss), losses);
        }
    }

    private static void addLoss(NodeContext ctx, HeadCode lossHead, Optional<RuleSetId> carriedBy, Money loss, Money left, YearLosses losses) {
        losses.arisen().merge(lossHead, loss, Money::plus);
        losses.left().merge(lossHead, left, Money::plus);
        leaveTheYear(ctx, lossHead, carriedBy, left, losses);
    }

    /**
     * The year's loss left under a head, to carry forward or, on a late return, lapsed where the row that carries it needs one
     * filed in time (W-630). {@code carriedBy} is empty for other sources, whose loss nothing carries.
     */
    private static void leaveTheYear(NodeContext ctx, HeadCode lossHead, Optional<RuleSetId> carriedBy, Money left, YearLosses losses) {
        boolean ends = left.isGreaterThan(Money.ZERO) && carriedBy.flatMap(row -> LossOfTheYear.lapsed(ctx, row, left, 1)).isPresent();
        (ends ? losses.lapsed() : losses.toCarryForward()).merge(lossHead, left, Money::plus);
    }

    private static Map<HeadCode, Money> nilUnder(Set<HeadCode> heads) {
        Map<HeadCode, Money> nil = new EnumMap<>(HeadCode.class);
        heads.forEach(head -> nil.put(head, Money.ZERO));
        return nil;
    }

    /** The line of an intraday loss, which no other income may take: carried forward whole, or ended by a late return. */
    private static void keepSpeculationLoss(SetOffContext run, Money loss) {
        run.lines().add(leavingLine(run, RuleSetIds.RS_SETOFF_CARRIED_SPECULATION, loss, loss,
                "intraday loss kept from every other head: carried forward against intraday profit (S2 s.113; 1961 s.73)",
                ReasonCodes.LOSS_CARRIED_FORWARD_SPECULATION));
    }

    /** What is left of a loss a return filed in time carries forward, or the line saying a late one ends it (W-630). */
    private static TraceLine leavingLine(SetOffContext run, RuleSetId carriedBy, Money loss, Money left, String text, ReasonCode reason) {
        NodeContext ctx = run.ctx();
        int sequence = run.lines().size() + 1;
        return LossOfTheYear.lapsed(ctx, carriedBy, left, sequence).orElseGet(() -> ctx
                .traceLine(sequence, ctx.ruleIdOf(carriedBy), StepKind.MEASURE, loss, left)
                .withLimitedBy(text).withReason(new Reason(reason, Map.of())));
    }

    /** The row a head's loss is set off under; the business head's is that of any business but speculation. */
    private static RuleId setOffRow(NodeContext ctx, HeadCode lossHead) {
        return ctx.ruleIdOf(switch (lossHead) {
            case HOUSE_PROPERTY -> RuleSetIds.RS_SETOFF_HOUSE_PROPERTY;
            case BUSINESS_OR_PROFESSION -> RuleSetIds.RS_SETOFF_BUSINESS;
            case SALARIES, CAPITAL_GAINS, OTHER_SOURCES -> RuleSetIds.RS_SETOFF_ACROSS_HEADS;
        });
    }

    /**
     * One head's loss: what may be set off, set off against the others in order, and what is left. Returns what no other head
     * took of a loss the law carries forward — a house-property loss, where the regime allows its set-off, and a loss of any
     * business but speculation; otherwise nil.
     */
    private static Money setOff(SetOffContext run, HeadCode lossHead, Money loss) {
        NodeContext ctx = run.ctx();
        TemporalContext t = ctx.inputs().temporal();
        List<TraceLine> lines = run.lines();
        boolean houseProperty = lossHead == HeadCode.HOUSE_PROPERTY;
        RuleId row = setOffRow(ctx, lossHead);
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
        if (lossHead == HeadCode.BUSINESS_OR_PROFESSION) {
            if (left.isGreaterThan(Money.ZERO)) {
                lines.add(leavingLine(run, RuleSetIds.RS_SETOFF_CARRIED_BUSINESS, loss, left,
                        "not set off: carried forward against business income (S2 s.112; 1961 s.72)", ReasonCodes.LOSS_CARRIED_FORWARD_BUSINESS));
            }
            return left;
        }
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
     * What one run's set-offs share: the order in use, and the heads' income, capital-gains parts and business profits, lowered in
     * place as each loss is absorbed, with the lines written so far (D-263).
     */
    private record SetOffContext(NodeContext ctx, OrderInUse order, Map<HeadCode, Money> income,
            CapitalGainsAbsorption parts, BusinessProfits business, List<TraceLine> lines, Map<HeadCode, Map<String, Money>> takenBy) {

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

    /** The income of each row of {@link SetOffRows} at one point of set-off: the heads', the businesses' and the parts'. */
    private record Snapshot(List<String> rows, Map<String, Money> income) {

        static Snapshot capture(Map<HeadCode, Money> heads, Map<CapitalGainsPart, Money> parts, BusinessProfits business) {
            Map<String, Money> income = new HashMap<>();
            List<String> rows = new ArrayList<>();
            heads.keySet().stream().filter(head -> head != HeadCode.CAPITAL_GAINS).forEach(head -> {
                rows.add(head.name());
                income.put(head.name(), heads.get(head));
            });
            if (heads.containsKey(HeadCode.BUSINESS_OR_PROFESSION)) {
                rows.add(SetOffRows.SPECULATION_BUSINESS);
                income.putAll(business.byRow());
            }
            parts.keySet().stream().map(CapitalGainsPart::value).sorted().forEach(rows::add);
            parts.forEach((part, gain) -> income.put(part.value(), gain));
            return new Snapshot(rows, income);
        }

        Money of(String row) {
            return income.getOrDefault(row, Money.ZERO);
        }
    }

    /**
     * Schedule CYLA's and BFLA's rows (W-093a Q4a, D-658): every head but capital gains, and every capital-gains part,
     * each with what the year's losses and the brought-forward losses took from it.
     */
    private static SetOffRows rows(SetOffContext run, Snapshot before, Snapshot afterCurrentYear, Snapshot after,
            YearLosses losses) {
        List<String> names = before.rows();
        List<SetOffRows.Row> rows = new ArrayList<>();
        for (String name : names) {
            Money remaining = afterCurrentYear.of(name);
            rows.add(new SetOffRows.Row(name, before.of(name), takenBy(run, HeadCode.HOUSE_PROPERTY, name),
                    takenBy(run, HeadCode.OTHER_SOURCES, name), takenBy(run, HeadCode.BUSINESS_OR_PROFESSION, name), remaining, remaining.minus(after.of(name)), after.of(name)));
        }
        return new SetOffRows(rows, losses.arisen(), losses.left());
    }

    private static Money takenBy(SetOffContext run, HeadCode lossHead, String row) {
        return run.takenBy().getOrDefault(lossHead, Map.of()).getOrDefault(row, Money.ZERO);
    }

    /** The other heads absorb up to {@code allowed} of the loss, in order; returns how much they took. */
    private static Money absorb(SetOffContext run, HeadCode lossHead, Money allowed, RuleId row) {
        OrderInUse order = run.order();
        List<TraceLine> lines = run.lines();
        Set<HeadCode> reached = reachedBy(run.ctx(), lossHead);
        Money remaining = allowed;
        for (HeadCode head : order.order().heads().stream().filter(reached::contains).toList()) {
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
                (head == HeadCode.BUSINESS_OR_PROFESSION ? run.business().take(taken, Set.of(BusinessProfits.Business.values()))
                        : Map.of(head.name(), taken)).forEach((name, amount) -> run.took(lossHead, name, amount));
                lines.add(run.ctx().traceLine(lines.size() + 1, row, StepKind.SET_OFF, available, taken)
                        .withLimitedBy(lossHead
                        + " loss against " + head + "; order " + order.order().heads() + ", " + order.basis())
                        .withReason(new Reason(ReasonCodes.LOSS_SET_OFF_AGAINST_HEAD, Map.of(
                                "loss", new ReasonFact.HeadFact(lossHead), "against", new ReasonFact.HeadFact(head)))));
            }
        }
        return allowed.minus(remaining);
    }

    /** The heads a loss may be set off against: for a business loss those {@code SETOFF-BUSINESS} names, otherwise every one. */
    private static Set<HeadCode> reachedBy(NodeContext ctx, HeadCode lossHead) {
        if (lossHead != HeadCode.BUSINESS_OR_PROFESSION) {
            return Set.of(HeadCode.values());
        }
        RuleId row = ctx.ruleIdOf(RuleSetIds.RS_SETOFF_BUSINESS);
        return Set.copyOf(RuleDefinitions.require(version(ctx, ctx.inputs().temporal(), row).definition(), AbsorptionOrder.class, row).heads());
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
                "S2 s.110; 1961 s.71B", Optional.empty()), Set.of(), years);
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
                Optional.of("S2 s.121; 1961 s.80")), Set.of(), years);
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
                "S2 s.113(2); 1961 s.73(2)", Optional.of("S2 s.121; 1961 s.80")), Set.of(BusinessProfits.Business.SPECULATION), years);
    }

    /**
     * The ledger's losses of any business but speculation, which the profit of any business may take (S2 s.112; 1961 s.72; W-622a).
     * They come after the intraday losses, which can meet intraday profit only.
     */
    private static CarriedLosses carriedBusinessLosses(NodeContext ctx, TemporalContext t) {
        RuleId row = ctx.ruleIdOf(RuleSetIds.RS_SETOFF_CARRIED_BUSINESS);
        LossCarryForward carry = RuleDefinitions.require(version(ctx, t, row).definition(), LossCarryForward.class, row);
        List<CarriedLoss> years = new ArrayList<>();
        ctx.inputs().ledgers().businessLossCarriedForward().forEach((arose, carried) -> years.add(new CarriedLoss(arose,
                Optional.of(carried.determinedInReturnFiledInTime()), List.of(new Portion(carried.remaining(), row, part -> true,
                        absorber -> "business loss of " + arose.label() + " against " + absorber + "; order: this year's set-off first,"
                                + " then earlier intraday losses, then the oldest year, against futures and options before intraday"
                                + " profit — the declared default, the Acts prescribing none (W-622a)")))));
        return new CarriedLosses(row, carry, new CarriedLossTexts("business loss", "S2 s.112(2); 1961 s.72(3)",
                "S2 s.112(1); 1961 s.72(1)", Optional.of("S2 s.121; 1961 s.80")), Set.of(BusinessProfits.Business.values()), years);
    }

    private static Function<String, String> capitalLossText(String term, TaxYearId arose,
            CapitalGainsAbsorptionOrder order) {
        return part -> term + "-term loss of " + arose.label() + " against " + part + "; order: this year's set-off"
                + " first, then the oldest year, its long-term loss first, the parts " + order.parts() + " — the"
                + " declared default, the Acts prescribing none (D-247)";
    }

    /** Whether the year has the business head: a year without one is set off, and elects, without it (W-448). */
    public static boolean hasBusinessHead(NodeContext ctx) {
        return ctx.inputs().hasBusinessIncome();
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
