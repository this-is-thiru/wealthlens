package com.thiru.wealthlens.tax.engine.optimise;

import com.thiru.wealthlens.tax.engine.api.OmittedIncome;
import com.thiru.wealthlens.tax.engine.api.RoomFamily;
import com.thiru.wealthlens.tax.engine.api.WeighedFact;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.pipeline.NodeRegistry;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Which unsettled fact could change the year's plan most (W-942). Each is supposed true by itself and the plan worked out again; what is at
 * stake is the tax that following today's plan would then cost beyond the new one. A fact that moves the tax and not the plan is at no
 * stake: there is nothing to do differently.
 */
public final class FactWeighing {

    private final NodeRegistry registry;
    private final RulePack pack;
    private final EngineInputs inputs;
    private final YearPlanning today;

    private FactWeighing(NodeRegistry registry, RulePack pack, EngineInputs inputs) {
        this.registry = registry;
        this.pack = pack;
        this.inputs = inputs;
        this.today = YearPlanning.of(registry, pack, inputs);
    }

    /**
     * The facts that would change the plan, the most tax at stake first, then the most money put aside for nothing.
     *
     * @param unsettled the families of entries the person has not finished
     * @param reported income others reported and the entries lack
     * @throws IllegalArgumentException if the inputs are refused, or no regime is open to the person
     */
    public static List<WeighedFact> weigh(NodeRegistry registry, RulePack pack, EngineInputs inputs, Set<RoomFamily> unsettled,
            List<OmittedIncome> reported) {
        FactWeighing weighing = new FactWeighing(registry, pack, inputs);
        List<Supposed> facts = new ArrayList<>();
        if (unsettled.contains(RoomFamily.RENT)) {
            weighing.rent().ifPresent(facts::add);
        }
        if (unsettled.contains(RoomFamily.DEDUCTIONS)) {
            facts.addAll(weighing.payments());
        }
        reported.forEach(income -> facts.add(new Supposed(WeighedFact.Kind.INCOME, income.rule(), income.omitted(), Optional.empty(),
                OmittedIncomePricing.adding(income.kind(), income.omitted()))));
        if (facts.isEmpty()) {
            return List.of();
        }
        YearPlanning.Advice advice = weighing.today.advice();
        return facts.stream().flatMap(fact -> weighing.weighed(fact, advice).stream()).filter(WeighedFact::changesThePlan)
                .sorted(Comparator.comparing(WeighedFact::taxAtStake).thenComparing(WeighedFact::putAsideForNothing).reversed()
                        .thenComparing(WeighedFact::rule)).toList();
    }

    private record Supposed(WeighedFact.Kind kind, String rule, Money sum, Optional<String> location, UnaryOperator<EnteredFacts> fill) {
    }

    /** Rent, in the first regime that counts any. */
    private Optional<Supposed> rent() {
        return today.regimes().stream().flatMap(regime -> RentRoomPricing.priced(registry, pack, pack.regimes().get(regime),
                        inputs.under(regime)).stream()).findFirst()
                .map(priced -> new Supposed(WeighedFact.Kind.RENT, priced.room().rule(), priced.room().rentNeeded(), priced.room().location(),
                        priced.fill()));
    }

    /** Each payment with room, the least any regime leaves: one that allows a deduction nothing shows its whole ceiling as room. */
    private List<Supposed> payments() {
        Map<String, DeductionRoomPricing.Priced> byRule = new LinkedHashMap<>();
        today.allRooms().forEach(priced -> byRule.merge(priced.room().rule(), priced,
                (one, other) -> other.room().room().isLessThan(one.room().room()) ? other : one));
        return byRule.values().stream().map(priced -> new Supposed(WeighedFact.Kind.PAYMENT, priced.room().rule(), priced.room().room(),
                Optional.empty(), priced.fill())).toList();
    }

    /** Empty, without the search for the least payment, once no tax is at stake and today's plan puts nothing aside. */
    private Optional<WeighedFact> weighed(Supposed fact, YearPlanning.Advice advice) {
        YearPlanning known = YearPlanning.of(registry, pack, new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(),
                fact.fill().apply(inputs.entered()), inputs.assessee(), inputs.family(), inputs.ledgers(), inputs.elections(),
                inputs.capitalGains(), inputs.filing()));
        YearPlanning.Costed without = known.withoutMoney();
        Money least = known.payingMost(without.bill()).map(YearPlanning.Costed::bill).orElse(without.bill());
        if (advice.withMoney().way().putAside().equals(Money.ZERO) && known.bill(advice.withoutMoney().way()).equals(without.bill())
                && known.bill(advice.withMoney().way()).equals(least)) {
            return Optional.empty();
        }
        YearPlanning.Advice better = new YearPlanning.Advice(without, known.withMoney(without.bill()));
        return Optional.of(new WeighedFact(fact.kind(), fact.rule(), fact.sum(), fact.location(),
                outcome(known, advice.withoutMoney(), better.withoutMoney()), outcome(known, advice.withMoney(), better.withMoney()),
                advice.withMoney().way().putAside().minus(better.withMoney().way().putAside()).floorAtZero(),
                YearPlanning.claims(pack, fact.rule()).flatMap(claim -> claim.guidance().mistakes().stream()).toList()));
    }

    private static WeighedFact.Outcome outcome(YearPlanning known, YearPlanning.Costed followed, YearPlanning.Costed best) {
        return new WeighedFact.Outcome(best.way().regime().value(), known.bill(followed.way()), best.bill(), best.way().putAside());
    }
}
