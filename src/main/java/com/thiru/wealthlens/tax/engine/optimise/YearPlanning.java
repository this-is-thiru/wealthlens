package com.thiru.wealthlens.tax.engine.optimise;

import com.thiru.wealthlens.tax.engine.api.PlannedStep;
import com.thiru.wealthlens.tax.engine.api.YearPlan;
import com.thiru.wealthlens.tax.engine.api.YearPlan.Kind;
import com.thiru.wealthlens.tax.engine.election.Election;
import com.thiru.wealthlens.tax.engine.election.HouseElection;
import com.thiru.wealthlens.tax.engine.election.RegimeElection;
import com.thiru.wealthlens.tax.engine.election.SetOffOrderElection;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeRegistry;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.rules.catalogue.ClaimCatalogueEntry;
import com.thiru.wealthlens.tax.engine.rules.catalogue.CompiledClaim;
import com.thiru.wealthlens.tax.engine.rules.catalogue.MoneyUse;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Every step the person can still take on the year, priced alone (W-940), and the steps that work best together (W-941).
 *
 * <p>Together means every combination: each regime open, each set of houses, each set-off order and each choice of the payments that put
 * money aside is a whole run, since what one saves turns on the others — two payments can fall in different slabs, and one can make the
 * other regime the cheaper. A tie keeps what the person has now, then the first choice; between ways of putting money aside, the least
 * money. A payment is then cut to the least that leaves the same bill, so a payment that adds nothing is dropped.
 *
 * <p>Money spent on something bought, as the year's claim catalogue marks it, is priced as a step but joins no set: whether to buy
 * health cover is not a tax question.
 */
public final class YearPlanning {

    /** A payment is suggested to the next hundred rupees: total income is rounded, so an exact rupee would be no more exact. */
    private static final Money PAYMENT_UNIT = Money.of("100");

    private final NodeRegistry registry;
    private final RulePack pack;
    private final EngineInputs inputs;

    /** The regimes open to the person, the one the inputs stand in first. */
    private final List<RegimeCode> regimes;

    /** What may be paid in each regime, with the sums its own run leaves room for. */
    private final Map<RegimeCode, List<DeductionRoomPricing.Priced>> rooms = new LinkedHashMap<>();

    /** What the person will not take: in no set, though still priced alone. */
    private final Set<PlannedStep> turnedDown;

    private YearPlanning(NodeRegistry registry, RulePack pack, EngineInputs inputs, Set<PlannedStep> turnedDown) {
        this.registry = registry;
        this.pack = pack;
        this.inputs = inputs;
        this.turnedDown = Set.copyOf(turnedDown);
        this.regimes = Stream.concat(Stream.of(inputs.regime()), new RegimeElection().candidates(rules(new RegimeElection(),
                inputs.regime())).stream()).distinct().toList();
        regimes.forEach(regime -> rooms.put(regime,
                DeductionRoomPricing.priced(registry, pack, pack.regimes().get(regime), inputs.under(regime))));
    }

    /** The same planning with everything already measured, but for what the person will not take. */
    private YearPlanning(YearPlanning measured, Set<PlannedStep> turnedDown) {
        this.registry = measured.registry;
        this.pack = measured.pack;
        this.inputs = measured.inputs;
        this.regimes = measured.regimes;
        this.rooms.putAll(measured.rooms);
        this.turnedDown = turnedDown;
    }

    /**
     * Planning for {@code inputs}, whose regime is the one the person stands in.
     *
     * @throws IllegalArgumentException if the inputs are refused, or no regime is open to the person
     */
    public static YearPlanning of(NodeRegistry registry, RulePack pack, EngineInputs inputs, Set<PlannedStep> turnedDown) {
        return new YearPlanning(registry, pack, inputs, turnedDown);
    }

    /** The same planning, had the entries been {@code entered}. */
    YearPlanning had(EnteredFacts entered) {
        return new YearPlanning(registry, pack, new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), entered,
                inputs.assessee(), inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(), inputs.filing()), turnedDown);
    }

    public YearPlan plan() {
        Money bill = bill(Way.asEntered(inputs.regime()));
        List<YearPlan.Step> steps = new ArrayList<>();
        regimeSteps(bill).forEach(steps::add);
        choiceStep(Kind.HOUSES, new HouseElection()).ifPresent(steps::add);
        choiceStep(Kind.SET_OFF_ORDER, new SetOffOrderElection()).ifPresent(steps::add);
        steps.addAll(paymentSteps());
        Advice advice = advice();
        YearPlan.Best best = best(advice, bill);
        return new YearPlan(bill, steps, best.withoutMoney(), best.withMoney(), turnedDown.stream()
                .sorted(Comparator.comparing(PlannedStep::kind).thenComparing(PlannedStep::code))
                .map(step -> new YearPlan.TurnedDown(step, advice.withMoney().bill().minus(allowing(step).advice().withMoney().bill())))
                .toList());
    }

    /** The two sets alone. */
    public YearPlan.Best best() {
        return best(advice(), bill(Way.asEntered(inputs.regime())));
    }

    private YearPlan.Best best(Advice advice, Money bill) {
        return new YearPlan.Best(bill, set(advice.withoutMoney(), bill), advice.paying().flatMap(costed -> set(costed, bill)));
    }

    private YearPlanning allowing(PlannedStep step) {
        return new YearPlanning(this, turnedDown.stream().filter(other -> !other.equals(step)).collect(Collectors.toUnmodifiableSet()));
    }

    private boolean isTurnedDown(Kind kind) {
        return turnedDown.stream().anyMatch(step -> step.kind() == kind);
    }

    /** The regimes the sets may stand in: the one the person stands in always, whatever else was turned down. */
    private Stream<RegimeCode> regimesTaken() {
        return regimes.stream().filter(regime -> regime.equals(inputs.regime())
                || !turnedDown.contains(new PlannedStep(Kind.REGIME, regime.value())));
    }

    /** What works best together: with no money put aside, and with it where that saves more. */
    record Advice(Costed withoutMoney, Optional<Costed> paying) {

        Costed withMoney() {
            return paying.orElse(withoutMoney);
        }
    }

    Advice advice() {
        Costed withoutMoney = withoutMoney();
        return new Advice(withoutMoney, withMoney(withoutMoney.bill()));
    }

    Costed withoutMoney() {
        return regimesTaken().map(regime -> best(regime, List.of())).min(Comparator.comparing(Costed::bill)).orElseThrow();
    }

    List<RegimeCode> regimes() {
        return regimes;
    }

    /** What each regime leaves room for, whether or not the year is over: a payment may have been made and not entered. */
    Stream<DeductionRoomPricing.Priced> allRooms() {
        return rooms.values().stream().flatMap(List::stream);
    }

    /** What can still be paid: nothing once the year is over. */
    private Map<RegimeCode, List<DeductionRoomPricing.Priced>> payable() {
        return inputs.asOfDate().isAfter(inputs.temporal().taxYearEnd()) ? Map.of() : rooms;
    }

    /** One way to file the year: what is chosen, empty where it stays as entered, and what is paid. */
    record Way(RegimeCode regime, Optional<List<Integer>> houses, Optional<List<HeadCode>> order, List<Paid> paid) {

        static Way asEntered(RegimeCode regime) {
            return new Way(regime, Optional.empty(), Optional.empty(), List.of());
        }

        Way paying(List<Paid> payments) {
            return new Way(regime, houses, order, payments);
        }

        Money putAside() {
            return paid.stream().map(Paid::sum).reduce(Money.ZERO, Money::plus);
        }
    }

    record Paid(DeductionRoomPricing.Priced room, Money sum) {
    }

    record Costed(Way way, Money bill) {
    }

    Money bill(Way way) {
        return DeductionRoomPricing.bill(run(way));
    }

    private PipelineRunner.Result run(Way way) {
        EnteredFacts entered = inputs.entered();
        for (Paid payment : way.paid()) {
            if (payment.sum().isGreaterThan(Money.ZERO)) {
                entered = payment.room().paying().apply(payment.sum()).apply(entered);
            }
        }
        EngineInputs filed = new EngineInputs(inputs.taxYear(), way.regime(), inputs.temporal(), entered, inputs.assessee(),
                inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(), inputs.filing());
        if (way.houses().isPresent()) {
            filed = new HouseElection().choosing(way.houses().get(), filed);
        }
        if (way.order().isPresent()) {
            filed = new SetOffOrderElection().choosing(way.order().get(), filed);
        }
        return PipelineRunner.run(registry, pack, pack.regimes().get(way.regime()), filed);
    }

    /** The rules as the election's node reads them, as {@code ElectionResolver} reads them (D-255). */
    private NodeContext rules(Election<?> election, RegimeCode regime) {
        return NodeContext.forRun(pack, pack.regimes().get(regime), inputs.under(regime)).forNode(registry.producing(election.node()));
    }

    /** The choices of an election other than the one the inputs already make. */
    private <T> List<T> others(Election<T> election, RegimeCode regime) {
        List<T> candidates = election.candidates(rules(election, regime));
        T now = election.stated(inputs).orElse(candidates.getFirst());
        return candidates.stream().filter(candidate -> !candidate.equals(now)).toList();
    }

    private static <T> List<Optional<T>> keepingFirst(List<T> others) {
        return Stream.concat(Stream.of(Optional.<T>empty()), others.stream().map(Optional::of)).toList();
    }

    private List<YearPlan.Step> regimeSteps(Money today) {
        RegimeElection election = new RegimeElection();
        return regimes.stream().skip(1).map(regime -> new Costed(Way.asEntered(regime), bill(Way.asEntered(regime))))
                .filter(moved -> moved.bill().isLessThan(today))
                .map(moved -> new YearPlan.Step(Kind.REGIME,
                        election.basis(moved.way().regime(), rules(election, moved.way().regime())).value(), Optional.empty(),
                        List.of(under(moved, Money.ZERO, today)))).toList();
    }

    private <T> Optional<YearPlan.Step> choiceStep(Kind kind, Election<T> election) {
        List<YearPlan.Under> under = new ArrayList<>();
        for (RegimeCode regime : regimes) {
            Money asEntered = bill(Way.asEntered(regime));
            others(election, regime).stream().map(choice -> choosing(election, choice, regime))
                    .map(way -> new Costed(way, bill(way))).min(Comparator.comparing(Costed::bill))
                    .filter(best -> best.bill().isLessThan(asEntered))
                    .ifPresent(best -> under.add(under(best, Money.ZERO, asEntered)));
        }
        if (under.isEmpty()) {
            return Optional.empty();
        }
        NodeContext rules = rules(election, inputs.regime());
        String basis = election.basis(election.candidates(rules).getFirst(), rules).value();
        return Optional.of(new YearPlan.Step(kind, basis, Optional.empty(), under));
    }

    private static <T> Way choosing(Election<T> election, T choice, RegimeCode regime) {
        List<HeadCode> order = election.absorptionOrder(choice);
        return new Way(regime, order.isEmpty() ? Optional.of(election.ownResidences(choice)) : Optional.empty(),
                order.isEmpty() ? Optional.empty() : Optional.of(order), List.of());
    }

    private static YearPlan.Under under(Costed taken, Money paid, Money before) {
        return new YearPlan.Under(taken.way().regime().value(), paid, before.minus(taken.bill()), taken.bill(),
                taken.way().houses().orElse(List.of()),
                taken.way().order().orElse(List.of()).stream().map(HeadCode::name).toList());
    }

    /** Each payment that saves tax somewhere, once, with every regime it saves in. */
    private List<YearPlan.Step> paymentSteps() {
        Map<String, List<YearPlan.Under>> byRule = new LinkedHashMap<>();
        payable().forEach((regime, priced) -> priced.stream().map(DeductionRoomPricing.Priced::room)
                .filter(room -> room.taxSaved().isGreaterThan(Money.ZERO))
                .forEach(room -> byRule.computeIfAbsent(room.rule(), rule -> new ArrayList<>()).add(new YearPlan.Under(regime.value(),
                        room.room(), room.taxSaved(), bill(Way.asEntered(regime)).minus(room.taxSaved()), List.of(), List.of()))));
        return byRule.entrySet().stream().map(entry -> new YearPlan.Step(Kind.PAYMENT, entry.getKey(),
                Optional.of(moneyUse(entry.getKey()).name()), entry.getValue())).toList();
    }

    /** What the year's claim catalogue says paying under {@code rule} does with the money; the rows a health payment fills share an entry. */
    private MoneyUse moneyUse(String rule) {
        return claims(pack, rule).flatMap(entry -> entry.moneyUse().stream()).findFirst()
                .orElseThrow(() -> new IllegalStateException("The claim catalogue does not say what paying under " + rule
                        + " does with the money"));
    }

    /** The year's claims that speak for {@code rule}, or for any of the rows joined in it. */
    static Stream<ClaimCatalogueEntry> claims(RulePack pack, String rule) {
        List<String> rows = Arrays.asList(rule.split(" \\+ "));
        return pack.claims().stream().map(CompiledClaim::entry).filter(entry -> speaksFor(entry, rows));
    }

    private static boolean speaksFor(ClaimCatalogueEntry entry, List<String> rows) {
        return Stream.concat(Stream.of(entry.rule()), entry.covers().stream()).anyMatch(rule -> rows.contains(rule.value()));
    }

    /** The regime's cheapest choice of houses and set-off order with {@code payments} made, what is entered now winning a tie. */
    private Costed best(RegimeCode regime, List<Paid> payments) {
        List<Optional<List<HeadCode>>> orders = keepingFirst(isTurnedDown(Kind.SET_OFF_ORDER) ? List.of()
                : others(new SetOffOrderElection(), regime));
        Costed best = null;
        for (Optional<List<Integer>> houses : keepingFirst(isTurnedDown(Kind.HOUSES) ? List.<List<Integer>>of()
                : others(new HouseElection(), regime))) {
            Way asOrdered = new Way(regime, houses, Optional.empty(), payments);
            PipelineRunner.Result run = run(asOrdered);
            best = cheaper(best, new Costed(asOrdered, DeductionRoomPricing.bill(run)));
            Set<List<List<HeadCode>>> tried = new HashSet<>();
            tried.add(whatMatters(orderNow(regime), run));
            for (Optional<List<HeadCode>> order : orders.subList(1, orders.size())) {
                if (tried.add(whatMatters(order.orElseThrow(), run))) {
                    Way way = new Way(regime, houses, order, payments);
                    best = cheaper(best, new Costed(way, bill(way)));
                }
            }
        }
        return best;
    }

    private static Costed cheaper(Costed best, Costed tried) {
        return best == null || tried.bill().isLessThan(best.bill()) ? tried : best;
    }

    private List<HeadCode> orderNow(RegimeCode regime) {
        SetOffOrderElection election = new SetOffOrderElection();
        return election.stated(inputs).orElseGet(() -> election.candidates(rules(election, regime)).getFirst());
    }

    /**
     * What of a set-off order can change the run: the turn of each head with a loss, and of each with income to take one. Two orders alike
     * in both set the same losses off alike. A year with business income reads the whole order, its head being set off in parts.
     */
    private List<List<HeadCode>> whatMatters(List<HeadCode> order, PipelineRunner.Result run) {
        if (inputs.hasBusinessIncome()) {
            return List.of(order);
        }
        Map<HeadCode, Money> heads = Map.of(HeadCode.SALARIES, ((MoneyValue) run.valueOf(NodeIds.SALARY_INCOME)).amount(),
                HeadCode.HOUSE_PROPERTY, ((HousePropertyHead) run.valueOf(NodeIds.HOUSEPROPERTY_INCOME)).total(),
                HeadCode.OTHER_SOURCES, ((OtherSourcesHead) run.valueOf(NodeIds.OTHERSOURCES_INCOME)).total(),
                HeadCode.CAPITAL_GAINS, ((CapitalGainsHead) run.valueOf(NodeIds.CAPITALGAINS_INCOME)).total());
        return List.of(order.stream().filter(head -> heads.get(head).isLessThan(Money.ZERO)).toList(),
                order.stream().filter(head -> heads.get(head).isGreaterThan(Money.ZERO)).toList());
    }

    /** What may be put aside in the regime, each payment whole, but for those turned down. */
    private List<Paid> puttingAside(RegimeCode regime) {
        return payable().getOrDefault(regime, List.of()).stream().filter(room -> moneyUse(room.room().rule()) == MoneyUse.PUT_ASIDE)
                .filter(room -> !turnedDown.contains(new PlannedStep(Kind.PAYMENT, room.room().rule())))
                .map(room -> new Paid(room, room.room().room())).toList();
    }

    /**
     * Every payment that puts money aside made whole, in each regime it beats {@code without} in: a deduction never raises the bill, so no
     * other choice of payments reaches a lesser one.
     */
    private List<Costed> payingAll(Money without) {
        return regimesTaken().filter(regime -> !puttingAside(regime).isEmpty()).map(regime -> best(regime, puttingAside(regime)))
                .filter(costed -> costed.bill().isLessThan(without)).toList();
    }

    /** The cheapest way that puts everything aside it can; empty where it beats {@code without} nowhere. */
    Optional<Costed> payingMost(Money without) {
        return payingAll(without).stream().min(Comparator.comparing(Costed::bill));
    }

    /** The least bill any payment that puts money aside reaches, with the least money that reaches it; empty where it beats {@code without} nowhere. */
    Optional<Costed> withMoney(Money without) {
        List<Costed> whole = payingAll(without);
        Optional<Money> least = whole.stream().map(Costed::bill).min(Comparator.naturalOrder());
        return least.flatMap(bill -> whole.stream().filter(costed -> costed.bill().equals(bill)).map(costed -> costed.way().regime())
                .flatMap(regime -> combinations(puttingAside(regime)).stream().map(payments -> best(regime, payments)))
                .filter(costed -> costed.bill().equals(bill)).map(this::cutToTheLeast)
                .min(Comparator.comparing(costed -> costed.way().putAside())));
    }

    /** Every choice of one or more of {@code payments}. */
    private static List<List<Paid>> combinations(List<Paid> payments) {
        return IntStream.range(1, 1 << payments.size()).mapToObj(chosen -> IntStream.range(0, payments.size())
                .filter(i -> (chosen & 1 << i) != 0).mapToObj(payments::get).toList()).toList();
    }

    /** The same way with each payment, the last first, cut to the least that leaves the bill where it is; a payment cut to nil is dropped. */
    private Costed cutToTheLeast(Costed full) {
        List<Paid> payments = new ArrayList<>(full.way().paid());
        for (int i = payments.size() - 1; i >= 0; i--) {
            Paid whole = payments.get(i);
            int enough = units(whole.sum());
            int tooLittle = -1;
            while (enough - tooLittle > 1) {
                int tried = (enough + tooLittle) / 2;
                payments.set(i, new Paid(whole.room(), sumOf(tried, whole.sum())));
                if (bill(full.way().paying(payments)).isGreaterThan(full.bill())) {
                    tooLittle = tried;
                } else {
                    enough = tried;
                }
            }
            payments.set(i, new Paid(whole.room(), sumOf(enough, whole.sum())));
        }
        return new Costed(full.way().paying(payments.stream().filter(paid -> paid.sum().isGreaterThan(Money.ZERO)).toList()),
                full.bill());
    }

    /** Payment units enough to cover {@code sum}, by doubling: {@link #sumOf} never suggests more than the sum itself. */
    private static int units(Money sum) {
        int units = 1;
        while (PAYMENT_UNIT.times(units).isLessThan(sum)) {
            units *= 2;
        }
        return units;
    }

    private static Money sumOf(int units, Money most) {
        return Money.min(PAYMENT_UNIT.times(units), most);
    }

    private Optional<YearPlan.StepSet> set(Costed costed, Money today) {
        if (!costed.bill().isLessThan(today)) {
            return Optional.empty();
        }
        Way way = costed.way();
        return Optional.of(new YearPlan.StepSet(way.regime().value(), way.houses(),
                way.order().map(order -> order.stream().map(HeadCode::name).toList()),
                way.paid().stream().map(paid -> new YearPlan.Payment(paid.room().room().rule(), paid.sum())).toList(),
                costed.bill(), today.minus(costed.bill())));
    }
}
