package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.election.Election;
import com.thiru.wealthlens.tax.engine.election.ElectionOutcome;
import com.thiru.wealthlens.tax.engine.election.ElectionResolver;
import com.thiru.wealthlens.tax.engine.election.HouseElection;
import com.thiru.wealthlens.tax.engine.election.RegimeElection;
import com.thiru.wealthlens.tax.engine.election.RegimeOffer;
import com.thiru.wealthlens.tax.engine.election.RegimeOffers;
import com.thiru.wealthlens.tax.engine.election.SetOffOrderElection;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.input.UnusedCapitalLoss;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsTaxByDate;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsTerm;
import com.thiru.wealthlens.tax.engine.node.ShippedNodes;
import com.thiru.wealthlens.tax.engine.node.TaxByBasisNode;
import com.thiru.wealthlens.tax.engine.pipeline.AdvanceTaxPosition;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.GainsTaxByDate;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.tax.engine.pipeline.InterestAndFees;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeRegistry;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.result.ComputationId;
import com.thiru.wealthlens.tax.engine.result.ComputationProjector;
import com.thiru.wealthlens.tax.engine.result.ComputationReceipt;
import com.thiru.wealthlens.tax.engine.result.TaxComputation;
import com.thiru.wealthlens.tax.engine.rules.condition.ConditionContext;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.condition.ReturnFacts;
import com.thiru.wealthlens.tax.engine.rules.filing.FilledCell;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrFormSelector;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrSelection;
import com.thiru.wealthlens.tax.engine.rules.filing.ScheduleMapper;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.regime.DeadlineSpec;
import com.thiru.wealthlens.tax.engine.rules.regime.ElectionKind;
import com.thiru.wealthlens.tax.engine.rules.regime.FormRef;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.rules.regime.VehicleRoute;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Runs the shipped pipeline. The engine reads no clock and fetches nothing: everything arrives in {@link EngineInputs}. What the
 * year's law says is {@link TaxLaw}'s, and what a change would save is {@link TaxOptimiser}'s (W-389d).
 */
@Component
@RequiredArgsConstructor
public class TaxCalculator {

    static final NodeRegistry REGISTRY = NodeRegistry.of(ShippedNodes.all());

    private final TaxLaw law;

    /**
     * The inputs' year under their regime.
     *
     * @throws IllegalArgumentException if the pack has no such regime, the person withdrew it for good, or the inputs are refused
     */
    public ComputedTax compute(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        PipelineRunner.Result run = PipelineRunner.run(REGISTRY, pack, openRegime(pack, inputs), inputs);
        ComputationId id = ComputationId.fresh();
        TaxComputation computation = ComputationProjector.project(run, inputs, id);
        InterestAndFees interestAndFees = (InterestAndFees) run.valueOf(NodeIds.INTEREST_AND_FEES);
        return new ComputedTax(
                new ComputedTax.Provenance(id.value(), ComputationReceipt.of(id, inputs.taxYear()).value(), inputs.taxYear().label(),
                        inputs.regime().value(), computation.inputs().sha256(),
                        computation.lawAndExec().values().stream().map(Object::toString).sorted().toList()),
                new ComputedTax.Figures(computation.totalIncome(), computation.netPayableBeforeFilingEffects(),
                        ((MoneyValue) run.valueOf(NodeIds.CREDITS)).amount(), ((MoneyValue) run.valueOf(NodeIds.ROUND_NETPAYABLE)).amount(),
                        ((MoneyValue) run.valueOf(NodeIds.CHAPTERVIII)).amount(),
                        ((HousePropertyHead) run.valueOf(NodeIds.HOUSEPROPERTY_INCOME)).total()
                                .plus(((OtherSourcesHead) run.valueOf(NodeIds.OTHERSOURCES_INCOME)).asMoney())),
                new ComputedTax.Dues(advanceTax((AdvanceTaxPosition) run.valueOf(NodeIds.ADVANCE_TAX), interestAndFees),
                        owed(interestAndFees, false), owed(interestAndFees, true)),
                new ComputedTax.Workings(steps(computation, pack), buckets((CapitalGainsHead) run.valueOf(NodeIds.CAPITALGAINS_INCOME)),
                        notices(run)));
    }

    private static List<ComputedTax.Notice> notices(PipelineRunner.Result run) {
        return run.annotations().stream().flatMap(annotation -> annotation.notices().stream()
                .map(notice -> new ComputedTax.Notice(annotation.sequence(), notice.severity().name(), notice.message(),
                        notice.relatedRules().stream().map(RuleId::value).toList()))).toList();
    }

    /**
     * The form the inputs' return of {@code kind} is furnished in, and every form's verdict (DR 21 I4; W-091, D-653). The
     * forms read the person's facts and answers, and the computed return: its node values, the heads it has income
     * under and its return facts.
     *
     * @throws IllegalArgumentException if no pack ships for the year, the regime is not the year's, the inputs are
     *     refused, no form of the year serves {@code kind}, or the return is late and {@code kind} is not, or the reverse
     */
    public ItrFormChoice chooseForm(EngineInputs inputs, ReturnKind kind) {
        RulePack pack = law.pack(inputs.taxYear());
        ReturnKindTiming.refusal(TaxLaw.returnDueDates(pack, inputs.taxYear()), inputs, kind).ifPresent(reason -> {
            throw new IllegalArgumentException(reason);
        });
        Set<String> kinds = TaxLaw.returnKinds(pack);
        if (!kinds.contains(kind.value())) {
            throw new IllegalArgumentException("No form for " + inputs.taxYear().label() + " serves the return kind "
                    + kind.value() + "; the year's kinds are " + kinds);
        }
        RegimeSpec regime = openRegime(pack, inputs);
        PipelineRunner.Result run = PipelineRunner.run(REGISTRY, pack, regime, inputs);
        ReturnFacts returned = ComputationProjector.project(run, inputs, ComputationId.fresh()).returnFacts();
        ConditionContext facts = NodeContext.forRun(pack, regime, inputs).conditions()
                .reporting(returned)
                .having(ReturnFigures.computedAmounts(run), ReturnFigures.headsWithIncome(returned, inputs));
        ItrSelection selection = ItrFormSelector.select(pack.itrForms().values(), inputs.assessee().type(), kind, facts);
        List<FilledCell> cells = selection.chosen()
                .map(form -> ScheduleMapper.fill(pack.itrForms().get(form),
                        ReturnFigures.figures(run, returned, inputs)))
                .orElse(List.of());
        List<IncomeOfAnother> entries = inputs.entered().incomeOfOthers();
        List<Money> amounts = ((OtherSourcesHead) run.valueOf(NodeIds.OTHERSOURCES_INCOME)).incomeOfOthers();
        List<ItrFormChoice.IncludedIncome> included = IntStream.range(0, entries.size())
                .mapToObj(i -> new ItrFormChoice.IncludedIncome(entries.get(i).relation(), entries.get(i).childMemberId(),
                        HeadCode.OTHER_SOURCES.name(), amounts.get(i))).toList();
        return ItrFormChoice.of(inputs.taxYear(), inputs.regime(), kind, selection, pack.itrForms(), cells, included);
    }

    /** Every candidate regime priced on these inputs. */
    public RegimeComparison compareRegimes(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        var outcome = ElectionResolver.resolve(new RegimeElection(), REGISTRY, pack, TaxLaw.regime(pack, inputs.regime()), inputs)
                .outcome();
        return new RegimeComparison(outcome.chosen().value(), outcome.mode().name(), outcome.alternatives().stream()
                .map(priced -> new RegimeComparison.Priced(priced.choice().value(), priced.netPayable())).toList(),
                standings(pack, inputs));
    }

    /**
     * The regime, the houses specified as self-occupied and the set-off order resolved together, each choice priced (W-394,
     * D-1147); the inputs are not changed, so a plain {@link #compute} still takes them as entered.
     *
     * @throws IllegalArgumentException if the pack has no such regime, or the inputs are refused
     */
    public ElectionComparison compareElections(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        List<Election<?>> elections = List.of(new RegimeElection(), new HouseElection(), new SetOffOrderElection());
        List<ElectionOutcome<?>> outcomes = ElectionResolver.resolveTogether(elections, REGISTRY, pack,
                TaxLaw.regime(pack, inputs.regime()), inputs).outcomes();
        List<String> names = List.of("REGIME", "HOUSES", "SET_OFF_ORDER");
        return new ElectionComparison(IntStream.range(0, elections.size())
                .mapToObj(i -> resolved(names.get(i), elections.get(i), outcomes.get(i), pack)).toList(), standings(pack, inputs));
    }

    /**
     * One election's outcome described by its own election. The resolver returns each outcome in the position of the election
     * that made it, so the outcome's choices are that election's: the cast restores the type the list's wildcard lost.
     */
    @SuppressWarnings("unchecked")
    private static <T> ElectionComparison.Resolved resolved(String name, Election<T> election, ElectionOutcome<?> made,
            RulePack pack) {
        ElectionOutcome<T> outcome = (ElectionOutcome<T>) made;
        return new ElectionComparison.Resolved(name, election.describe(outcome.chosen(), pack), outcome.mode().name(),
                outcome.alternatives().stream().map(alternative -> new ElectionComparison.Priced(
                        election.describe(alternative.choice(), pack), alternative.netPayable(), election.ownResidences(alternative.choice()),
                        election.absorptionOrder(alternative.choice()).stream().map(HeadCode::name).toList())).toList());
    }

    /**
     * Each regime the person may move to from the one that applies with nothing done, priced against it, with the deadline and
     * the vehicle the year's pack states (W-114b, D-667): opting out of the default, or withdrawing an earlier choice, which is
     * made where the choice is (Rules 1962 r.21AGA(2); Rules 2026 r.136; W-082e). Empty where the comparison does not price the
     * regime that applies.
     *
     * @throws IllegalArgumentException where no pack ships for the year
     * @throws IllegalStateException where a deadline names a provision whose due date a draft does not hold
     */
    public List<RegimeElectionDue> regimeElection(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        Map<String, Money> bills = compareRegimes(inputs).priced().stream()
                .collect(Collectors.toMap(RegimeComparison.Priced::regime, RegimeComparison.Priced::bill));
        Money standingBill = bills.get(RegimeOffers.standing(pack, inputs).value());
        if (standingBill == null) {
            return List.of();
        }
        return RegimeOffers.of(pack, inputs).stream().flatMap(offer -> optionActedOn(offer).stream().map(option -> {
            VehicleRoute route = option.election().vehicleFor(RegimeOffers.factsOf(option, pack, inputs));
            return new RegimeElectionDue(offer.code().value(),
                    Optional.of(option.code().value()).filter(code -> offer instanceof RegimeOffer.ByWithdrawal),
                    dueBy(option.election().deadline(), inputs), route.vehicle().name(), route.form().map(FormRef::number),
                    standingBill, bills.get(offer.code().value()));
        })).toList();
    }

    /** The regime whose option a move to {@code offer} exercises or withdraws; empty where the offer is no move. */
    private static Optional<RegimeSpec> optionActedOn(RegimeOffer offer) {
        return switch (offer) {
            case RegimeOffer.Available open -> Optional.of(open.regime())
                    .filter(regime -> regime.election().kind() == ElectionKind.OPT_OUT);
            case RegimeOffer.ByWithdrawal moving -> Optional.of(moving.withdrawn());
            case RegimeOffer.Continuing ignored -> Optional.empty();
            case RegimeOffer.Barred ignored -> Optional.empty();
        };
    }

    private static List<RegimeStanding> standings(RulePack pack, EngineInputs inputs) {
        return RegimeOffers.of(pack, inputs).stream().map(RegimeStanding::of).toList();
    }

    /** The regime computed under, refused where the person withdrew it for good (W-082e). */
    private static RegimeSpec openRegime(RulePack pack, EngineInputs inputs) {
        RegimeSpec regime = TaxLaw.regime(pack, inputs.regime());
        RegimeOffers.barredByWithdrawal(regime, pack, inputs).ifPresent(reason -> {
            throw new IllegalArgumentException(reason);
        });
        return regime;
    }

    /**
     * A deadline as a date. {@code FilingFacts.dueDate} is the due date of the return, which the pack names a deadline by
     * ({@link DeadlineSpec.ReturnDueDate}, W-389b); a pack can state no other provision's due date (W-489a).
     */
    static Optional<LocalDate> dueBy(DeadlineSpec deadline, EngineInputs inputs) {
        return switch (deadline) {
            case DeadlineSpec.ReturnDueDate ignored -> Optional.of(inputs.filing().dueDate());
            case DeadlineSpec.WithTheReturn ignored -> Optional.empty();
            case DeadlineSpec.NoDeadline ignored -> Optional.empty();
        };
    }

    /**
     * Each sale's gain and term, by the capital-gains step alone: the same as {@link #compute}'s in a whole year, and all there
     * is in a year held for capital gains only (W-636).
     *
     * @throws IllegalArgumentException where the year ships neither way, or a sale is one no row covers
     */
    public List<ComputedTax.Bucket> gains(EngineInputs inputs) {
        return buckets(capitalGains(inputs));
    }

    /**
     * The year's capital loss, short-term and long-term together, that its own gains did not take, by the capital-gains step alone as
     * {@link #gains} (W-960).
     *
     * @throws IllegalArgumentException as {@link #gains}
     */
    public Money capitalLossLeft(EngineInputs inputs) {
        CapitalGainsHead head = capitalGains(inputs);
        return head.shortTermLossLeft().plus(head.longTermLossLeft());
    }

    /**
     * The capital losses the year leaves for later years, by the year each arose, oldest first (W-964); none of the year's own where its
     * return is late.
     *
     * @throws IllegalArgumentException as {@link #compute}
     */
    public List<UnusedCapitalLoss> capitalLossesToCarry(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        PipelineRunner.Result run = PipelineRunner.run(REGISTRY, pack, openRegime(pack, inputs), inputs);
        return ((HeadsAfterSetOff) run.valueOf(NodeIds.SETOFF)).losses().capitalLosses();
    }

    /**
     * The capital gains that would still bear no tax this year, after its losses are set off (W-967).
     *
     * @throws IllegalArgumentException as {@link #compute}
     */
    public List<TaxFreeGain> taxFreeGains(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        PipelineRunner.Result run = PipelineRunner.run(REGISTRY, pack, openRegime(pack, inputs), inputs);
        NodeContext context = NodeContext.forRun(pack, openRegime(pack, inputs), inputs).forNode(new TaxByBasisNode());
        return TaxByBasisNode.untaxedBands(context, (HeadsAfterSetOff) run.valueOf(NodeIds.SETOFF)).stream()
                .map(band -> new TaxFreeGain(band.rate().value(), band.limit(), band.left())).toList();
    }

    private CapitalGainsHead capitalGains(EngineInputs inputs) {
        RulePack pack = law.packForGains(inputs.taxYear());
        CapitalGainsNode node = new CapitalGainsNode();
        NodeContext context = NodeContext.forRun(pack, TaxLaw.regime(pack, inputs.regime()), inputs).forNode(node);
        return (CapitalGainsHead) node.evaluate(context).value();
    }

    /**
     * The flat-rate tax on the gains of a year whose rates changed inside it (W-639); empty for any other year.
     *
     * @throws IllegalArgumentException as {@link #gains}
     */
    public Optional<GainsTax> gainsTax(EngineInputs inputs) {
        RulePack pack = law.packForGains(inputs.taxYear());
        CapitalGainsNode node = new CapitalGainsNode();
        NodeContext context = NodeContext.forRun(pack, TaxLaw.regime(pack, inputs.regime()), inputs).forNode(node);
        return CapitalGainsTaxByDate.of(context, ((CapitalGainsHead) node.evaluate(context).value()).bucketOutcomes())
                .map(TaxCalculator::gainsTaxOf);
    }

    private static GainsTax gainsTaxOf(GainsTaxByDate byDate) {
        List<GainsTax.Line> lines = byDate.lines().stream().map(line -> new GainsTax.Line(line.name(), line.gain(), line.exempt(),
                line.rate().map(Rate::asPercentLabel), line.tax())).toList();
        Optional<Money> tax = byDate.notWorkedOut().isPresent() ? Optional.empty()
                : Optional.of(lines.stream().flatMap(line -> line.tax().stream()).reduce(Money.ZERO, Money::plus));
        return new GainsTax(lines, tax, byDate.shortTermLossLeft(), byDate.longTermLossLeft(), GainsTax.LEAVES_OUT, byDate.notWorkedOut());
    }

    /**
     * The term of a lot with these facts, by the row the year's pack holds for it: what a sale on the facts' date would be (W-160g).
     * The term alone, since whether anything is charged turns on a sale that has not happened.
     *
     * @param inputs the year and regime, which choose the rows
     * @throws IllegalArgumentException where no row covers the lot
     */
    public HeldTerm termIfSold(EngineInputs inputs, CapitalGainsInput.BucketFacts facts) {
        RulePack pack = law.packForGains(inputs.taxYear());
        NodeContext context = NodeContext.forRun(pack, TaxLaw.regime(pack, inputs.regime()), inputs).forNode(new CapitalGainsNode());
        CapitalGainsInput.Bucket bucket = new CapitalGainsInput.Bucket(Money.ZERO, Money.ZERO, List.of(), facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        BucketOutcome.TermDecision decision = CapitalGainsTerm.of(context, bucket, Money.ZERO, new ArrayList<>());
        return new HeldTerm(decision.term().name(), decision.row().value(), decision.months(),
                decision.months().map(months -> CapitalGainsTerm.longTermFrom(facts.acquiredOn(), months)));
    }

    /**
     * A held lot's term.
     *
     * @param term long or short
     * @param row the {@code RS-CG-TERM} row it met
     * @param months that row's holding period; empty where the row deems the lot short-term whatever its holding (W-437a2)
     * @param longTermFrom the first day a sale of the lot is long-term under that row; empty where it never is
     */
    public record HeldTerm(String term, String row, Optional<Integer> months, Optional<LocalDate> longTermFrom) {
    }

    private static List<ComputedTax.Bucket> buckets(CapitalGainsHead head) {
        return head.bucketOutcomes().stream().map(outcome -> {
            Optional<BucketOutcome.TermDecision> decision = outcome.term();
            return new ComputedTax.Bucket(outcome.facts(), outcome.gain(), outcome.charges().stream()
                    .map(c -> new ComputedTax.Bucket.Charge(c.side(), c.code(), c.amount(), c.limb())).toList(),
                    decision.map(d -> d.term().name()), decision.map(d -> d.row().value()),
                    decision.flatMap(BucketOutcome.TermDecision::months), outcome.leftOutBy().map(RuleId::value));
        }).toList();
    }

    private static ComputedTax.AdvanceTax advanceTax(AdvanceTaxPosition position, InterestAndFees owed) {
        return new ComputedTax.AdvanceTax(position.liable(), position.amount(), position.instalments().stream()
                .map(i -> new ComputedTax.AdvanceTax.Instalment(i.dueOn(), i.dueByThen(), i.paidByThen(), i.stillOwed())).toList(),
                owed.reliefPaidBy());
    }

    /** The items the person owes, or with {@code receivable} the interest added to a refund (W-112b C4a). */
    private static List<ComputedTax.Owed> owed(InterestAndFees owed, boolean receivable) {
        return owed.items().stream().filter(item -> (item.kind() == InterestAndFees.Kind.RECEIVABLE) == receivable)
                .map(item -> new ComputedTax.Owed(item.rule().value(), item.kind().name(), item.amount())).toList();
    }

    private static List<ComputedTax.Step> steps(TaxComputation computation, RulePack pack) {
        return computation.trace().stream()
                .map(line -> new ComputedTax.Step(line.sequence(), line.node().value(), line.rule().value(), line.kind().name(),
                        line.limitedBy().orElse(""), ExplanationRenderer.money(line.in()), ExplanationRenderer.money(line.out()),
                        ExplanationRenderer.explain(line, pack.explanations())))
                .toList();
    }
}
