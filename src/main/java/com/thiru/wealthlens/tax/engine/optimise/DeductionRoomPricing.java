package com.thiru.wealthlens.tax.engine.optimise;

import com.thiru.wealthlens.tax.engine.api.DeductionPayment;
import com.thiru.wealthlens.tax.engine.api.DeductionRoom;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.HealthPayment;
import com.thiru.wealthlens.tax.engine.input.HealthPaymentKind;
import com.thiru.wealthlens.tax.engine.input.QualifyingPayment;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeRegistry;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.rules.cap.AggregateWithCeiling;
import com.thiru.wealthlens.tax.engine.rules.component.ComponentDefinition;
import com.thiru.wealthlens.tax.engine.rules.component.ComponentKind;
import com.thiru.wealthlens.tax.engine.rules.generated.ComponentCodes;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * The room left under a deduction's ceiling and what filling it saves (W-114a, D-666; W-114c, D-668).
 *
 * <p><b>Schedule XV</b> (2025 s.123; 1961 s.80C): the row's ceiling less what the run allowed, read off its deduction
 * line; priced by a second run with the room paid in the first contributor the row leaves without a sub-cap, so the row's
 * data, not this class, chooses it. A life insurance premium is passed over: it is entered with its policy (D-134).
 *
 * <p><b>Health</b> (s.126; 80D): every contributor has a sub-cap and the row turns on whom a payment covers and their age,
 * so the room is found by filling: one run with a premium as large as the largest ceiling those rows hold, covering the
 * assessee, and one covering every living parent the family lists. The rise in those rows' deduction lines is the room,
 * which is also what the premium takes, since within a cap a rupee paid is a rupee deducted; the fall in the bill is the
 * saving. The engine picks the row, the limb and the senior rate inside the run (D-252).
 *
 * <p><b>Own NPS</b> (s.124(3); 80CCD(1B)): claimed under s.124(3) before s.123 (W-114d, D-669), so it fills rupee for
 * rupee — the room is the row's ceiling less its line's allowed, paid as the row's own-contribution pay line on the first
 * employment; none without an employment.
 */
public final class DeductionRoomPricing {

    private static final List<RuleSetId> HEALTH = List.of(RuleSetIds.RS_DED_HEALTH_FAMILY,
            RuleSetIds.RS_DED_HEALTH_FAMILY_SENIOR, RuleSetIds.RS_DED_HEALTH_PARENTS, RuleSetIds.RS_DED_HEALTH_PARENTS_SENIOR);

    private DeductionRoomPricing() {
    }

    /** The runs a price is measured on: the inputs as they stand, and what is needed to run them again. */
    private record Pricing(NodeRegistry registry, RulePack pack, RegimeSpec regime, EngineInputs inputs,
            PipelineRunner.Result base) {

        PipelineRunner.Result run(EngineInputs filled) {
            return PipelineRunner.run(registry, pack, regime, filled);
        }

        EngineInputs with(EnteredFacts entered) {
            return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), entered, inputs.assessee(),
                    inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(), inputs.filing());
        }
    }

    /**
     * A room and what pays into it: the change to the entered facts, applied to whatever facts it is given, so several rooms can be
     * filled in one run with the definition pricing uses (W-122b C3a, D-720), or paid in part (W-941).
     *
     * @param available the rise in the deduction, zero where the regime bars a row whose ceiling is still shown
     * @param filledWith the sum the room was priced with
     * @param paying the change that pays a sum in
     */
    record Priced(DeductionPayment payment, Money available, DeductionRoom room, Money filledWith, Function<Money, UnaryOperator<EnteredFacts>> paying) {

        UnaryOperator<EnteredFacts> fill() {
            return paying.apply(filledWith);
        }
    }

    /**
     * Schedule XV's room, then the assessee's health cover and the parents', then own NPS: each where it has room.
     *
     * @throws IllegalStateException where a set holds more than one row and the run chose none, or no contributor can
     *     carry the room — a pack that changed under this
     */
    public static List<DeductionRoom> price(NodeRegistry registry, RulePack pack, RegimeSpec regime, EngineInputs inputs) {
        return priced(registry, pack, regime, inputs).stream().map(Priced::room).toList();
    }

    /** Only room the regime allows, including a deduction that saves no tax. */
    public static Map<DeductionPayment, DeductionRoom> roomToPay(NodeRegistry registry, RulePack pack, RegimeSpec regime, EngineInputs inputs) {
        return priced(registry, pack, regime, inputs).stream().filter(price -> price.available().isGreaterThan(Money.ZERO))
                .collect(Collectors.toUnmodifiableMap(Priced::payment, price -> new DeductionRoom(price.room().rule(), price.room().counted(),
                        price.available(), price.room().taxSaved())));
    }

    /** Apply the very change used to measure this room, including a partial payment. */
    public static EngineInputs paying(NodeRegistry registry, RulePack pack, RegimeSpec regime, EngineInputs inputs,
            DeductionPayment payment, Money amount) {
        Priced price = priced(registry, pack, regime, inputs).stream().filter(candidate -> candidate.payment() == payment)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("There is no room for this payment"));
        EnteredFacts entered = price.paying().apply(amount).apply(inputs.entered());
        return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), entered, inputs.assessee(),
                inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(), inputs.filing());
    }

    /** Each room with its fill, in {@link #price}'s order. */
    static List<Priced> priced(NodeRegistry registry, RulePack pack, RegimeSpec regime, EngineInputs inputs) {
        Pricing pricing = new Pricing(registry, pack, regime, inputs, PipelineRunner.run(registry, pack, regime, inputs));
        List<Priced> rooms = new ArrayList<>();
        scheduleXv(pricing).ifPresent(rooms::add);
        Money healthCeiling = HEALTH.stream().flatMap(set -> pack.ruleSet(set).members().stream())
                .map(id -> ceiling(pack, id, inputs)).reduce(Money.ZERO, Money::max);
        Set<RuleId> healthRows = pack.membersOf(HEALTH);
        byFilling(DeductionPayment.HEALTH_FAMILY, pricing, healthRows, healthCeiling, premium -> facts -> facts.withHealthPayments(plus(facts.healthPayments(),
                new HealthPayment(HealthPaymentKind.INSURANCE_PREMIUM, true, List.of(), premium, false, 1)))).ifPresent(rooms::add);
        List<String> parents = parents(inputs.family());
        if (!parents.isEmpty()) {
            byFilling(DeductionPayment.HEALTH_PARENTS, pricing, healthRows, healthCeiling, premium -> facts -> facts.withHealthPayments(plus(facts.healthPayments(),
                    new HealthPayment(HealthPaymentKind.INSURANCE_PREMIUM, false, parents, premium, false, 1)))).ifPresent(rooms::add);
        }
        ownPension(pricing).ifPresent(rooms::add);
        return List.copyOf(rooms);
    }

    private static Optional<Priced> scheduleXv(Pricing pricing) {
        RulePack pack = pricing.pack();
        EngineInputs inputs = pricing.inputs();
        List<RuleId> members = pack.ruleSet(RuleSetIds.RS_DED_SCHEDULE_XV).members();
        Optional<TraceLine> line = pricing.base().trace().stream()
                .filter(traced -> traced.kind() == StepKind.DEDUCTION && members.contains(traced.rule()))
                .findFirst();
        RuleRow row = pack.rule(line.map(TraceLine::rule).orElseGet(() -> onlyMember(members)));
        AggregateWithCeiling cap = cap(row, inputs);
        Money allowed = line.map(traced -> ((MoneyValue) traced.out()).amount()).orElse(Money.ZERO);
        Money room = cap.ceiling().minus(allowed);
        if (!room.isGreaterThan(Money.ZERO)) {
            return Optional.empty();
        }
        ComponentCode carrier = carrier(pack.components(), inputs.taxYear(), cap, row.id());
        Function<Money, UnaryOperator<EnteredFacts>> paying = sum -> facts -> {
            List<QualifyingPayment> payments = new ArrayList<>(facts.qualifyingPayments());
            payments.add(new QualifyingPayment(carrier, sum));
            return facts.withQualifyingPayments(payments);
        };
        PipelineRunner.Result filled = pricing.run(pricing.with(paying.apply(room).apply(inputs.entered())));
        Money saved = bill(pricing.base()).minus(bill(filled)).floorAtZero();
        Money available = deducted(filled, Set.of(row.id())).getOrDefault(row.id(), Money.ZERO).minus(allowed);
        return Optional.of(new Priced(DeductionPayment.SCHEDULE_XV, available, new DeductionRoom(row.id().value(), allowed, room, saved), room, paying));
    }

    private static Optional<Priced> ownPension(Pricing pricing) {
        RulePack pack = pricing.pack();
        EngineInputs inputs = pricing.inputs();
        List<Employment> employments = inputs.entered().employments();
        if (employments.isEmpty()) {
            return Optional.empty();
        }
        RuleRow row = pack.rule(onlyMember(pack.ruleSet(RuleSetIds.RS_DED_NPS_OWN).members()));
        AggregateWithCeiling cap = cap(row, inputs);
        Money allowed = deducted(pricing.base(), Set.of(row.id())).getOrDefault(row.id(), Money.ZERO);
        Money room = cap.ceiling().minus(allowed);
        if (!room.isGreaterThan(Money.ZERO)) {
            return Optional.empty();
        }
        ComponentCode contribution = cap.contributors().stream()
                .filter(code -> pack.components().containsKey(code)
                        && pack.components().get(code).kind() == ComponentKind.EMPLOYEE_CONTRIBUTION)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(row.id() + " has no contributor paid out of pay"));
        Function<Money, UnaryOperator<EnteredFacts>> paying = sum -> facts -> {
            Employment first = facts.employments().getFirst();
            List<SalaryComponent> pay = new ArrayList<>(first.components());
            pay.add(new SalaryComponent(contribution, sum));
            List<Employment> withPay = new ArrayList<>(facts.employments());
            withPay.set(0, new Employment(pay, first.termsIncludeDearnessAllowance(), first.employerKind(),
                    first.dearnessAllowanceCountsForRetirement(), first.companyEmployer()));
            return facts.withEmployments(withPay);
        };
        PipelineRunner.Result filled = pricing.run(pricing.with(paying.apply(room).apply(inputs.entered())));
        Money available = deducted(filled, Set.of(row.id())).getOrDefault(row.id(), Money.ZERO).minus(allowed);
        return Optional.of(new Priced(DeductionPayment.OWN_NPS, available, new DeductionRoom(row.id().value(), allowed, room,
                bill(pricing.base()).minus(bill(filled)).floorAtZero()), room, paying));
    }

    /**
     * The rows among {@code rows} whose deduction lines rose once {@code sum} was paid: what they counted before, by how much they
     * rose, and the fall in the bill.
     */
    private static Optional<Priced> byFilling(DeductionPayment payment, Pricing pricing, Set<RuleId> rows, Money sum,
            Function<Money, UnaryOperator<EnteredFacts>> paying) {
        PipelineRunner.Result run = pricing.run(pricing.with(paying.apply(sum).apply(pricing.inputs().entered())));
        Map<RuleId, Money> before = deducted(pricing.base(), rows);
        Map<RuleId, Money> after = deducted(run, rows);
        List<RuleId> rose = after.keySet().stream()
                .filter(row -> after.get(row).isGreaterThan(before.getOrDefault(row, Money.ZERO)))
                .toList();
        if (rose.isEmpty()) {
            return Optional.empty();
        }
        Money counted = rose.stream().map(row -> before.getOrDefault(row, Money.ZERO)).reduce(Money.ZERO, Money::plus);
        Money room = rose.stream().map(after::get).reduce(Money.ZERO, Money::plus).minus(counted);
        return Optional.of(new Priced(payment, room, new DeductionRoom(rose.stream().map(RuleId::value).collect(Collectors.joining(" + ")),
                counted, room, bill(pricing.base()).minus(bill(run)).floorAtZero()), sum, paying));
    }

    private static Map<RuleId, Money> deducted(PipelineRunner.Result run, Set<RuleId> rows) {
        Map<RuleId, Money> deducted = new TreeMap<>(Comparator.comparing(RuleId::value));
        run.trace().stream().filter(line -> line.kind() == StepKind.DEDUCTION && rows.contains(line.rule()))
                .forEach(line -> deducted.merge(line.rule(), ((MoneyValue) line.out()).amount(), Money::plus));
        return deducted;
    }

    /** The family's living parents, by id. */
    private static List<String> parents(FamilySnapshot family) {
        return family.members().stream()
                .filter(person -> person.relationship() == FamilySnapshot.Relationship.PARENT && person.dateOfDeath().isEmpty())
                .map(FamilySnapshot.Member::id)
                .toList();
    }

    private static List<HealthPayment> plus(List<HealthPayment> payments, HealthPayment added) {
        List<HealthPayment> all = new ArrayList<>(payments);
        all.add(added);
        return all;
    }

    private static AggregateWithCeiling cap(RuleRow row, EngineInputs inputs) {
        return (AggregateWithCeiling) TemporallyApportionedCap.governingVersion(row, inputs.temporal()).cap().orElseThrow();
    }

    private static Money ceiling(RulePack pack, RuleId row, EngineInputs inputs) {
        return cap(pack.rule(row), inputs).ceiling();
    }

    static RuleId onlyMember(List<RuleId> members) {
        if (members.size() != 1) {
            throw new IllegalStateException("Schedule XV's set holds " + members + " and the run deducted under none;"
                    + " a row cannot be chosen outside the run (D-252)");
        }
        return members.getFirst();
    }

    /** The first contributor with no sub-cap that is a qualifying payment live in the year. */
    static ComponentCode carrier(Map<ComponentCode, ComponentDefinition> components, TaxYearId year, AggregateWithCeiling cap,
            RuleId row) {
        return cap.contributors().stream()
                .filter(code -> !cap.subCaps().containsKey(code) && !code.equals(ComponentCodes.LIFE_INSURANCE_PREMIUM))
                .filter(code -> {
                    ComponentDefinition definition = components.get(code);
                    return definition != null && definition.kind() == ComponentKind.QUALIFYING_PAYMENT
                            && definition.lifecycle().isLiveIn(year);
                })
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(row + " has no contributor without a sub-cap that is a"
                        + " qualifying payment live in " + year.label()));
    }

    static Money bill(PipelineRunner.Result run) {
        return ((MoneyValue) run.valueOf(NodeIds.TAX_NETPAYABLE)).amount();
    }
}
