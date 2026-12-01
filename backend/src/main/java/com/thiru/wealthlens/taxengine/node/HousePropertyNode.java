package com.thiru.wealthlens.taxengine.node;

import com.thiru.wealthlens.taxengine.input.HouseOccupancy;
import com.thiru.wealthlens.taxengine.input.HouseProperty;
import com.thiru.wealthlens.taxengine.pipeline.ComputationNode;
import com.thiru.wealthlens.taxengine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.taxengine.pipeline.NodeContext;
import com.thiru.wealthlens.taxengine.pipeline.NodeResult;
import com.thiru.wealthlens.taxengine.rules.cap.CapContext;
import com.thiru.wealthlens.taxengine.rules.condition.ItemFacts;
import com.thiru.wealthlens.taxengine.rules.definition.OwnResidenceHouses;
import com.thiru.wealthlens.taxengine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.taxengine.rules.generated.NodeIds;
import com.thiru.wealthlens.taxengine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.taxengine.rules.id.BaseId;
import com.thiru.wealthlens.taxengine.rules.id.ItemFactId;
import com.thiru.wealthlens.taxengine.rules.id.NodeId;
import com.thiru.wealthlens.taxengine.rules.id.RuleSetId;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Income from house property (S2 ss.20–24; 1961 ss.22–26; {@code DR 01} R16; {@code DR 06} G1.4; D-155, D-156): for
 * each property its annual value — nil for a specified own residence, else the higher of what it might let for and
 * the rent, the rent where a vacancy brought it below, less the local taxes paid — less thirty per cent, with arrears
 * of rent less thirty per cent, the assessee's share of it, less the interest on what the assessee borrowed for it
 * ({@link HousePropertyInterest}); the head is their sum, less the own residences' interest within its limits.
 *
 * <p>A property below nil is set off against the others under the head, as S2 s.108(1) and 1961 s.70 set off a
 * loss from one source against another under the same head; the head itself below nil is a loss, which {@link
 * SetOffNode} sets off against the other heads (D-217).
 */
public final class HousePropertyNode implements ComputationNode {

    private static final BaseId ANNUAL_VALUE = new BaseId("ANNUAL_VALUE");
    private static final BaseId ARREARS = new BaseId("ARREARS");
    private static final BaseId UNREALISED_RENT = new BaseId("UNREALISED_RENT");

    /** How the owner used the house — the {@code HouseOccupancy} name — which the house rows read (W-157, D-355). */
    static final ItemFactId OCCUPANCY = new ItemFactId("house.occupancy");

    @Override
    public NodeId produces() {
        return NodeIds.HOUSEPROPERTY_INCOME;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of();
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        Set<RuleSetId> rules = new HashSet<>(Set.of(RuleSetIds.RS_HP_ANNUAL_VALUE, RuleSetIds.RS_HP_OWN_RESIDENCE,
                RuleSetIds.RS_HP_STANDARD_DEDUCTION, RuleSetIds.RS_HP_ARREARS, RuleSetIds.RS_HP_UNREALISED_RENT,
                RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER, RuleSetIds.RS_DED_HOUSE_LOAN));
        rules.addAll(HousePropertyInterest.RULES);
        return Set.copyOf(rules);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        List<HouseProperty> properties = ctx.inputs().entered().houseProperties();
        if (properties.isEmpty()) {
            return NodeResult.untraced(new HousePropertyHead(Money.ZERO, List.of()));
        }
        TemporalContext t = ctx.inputs().temporal();
        requireOwnResidencesWithinLimit(ctx, t, properties);
        HousePropertyInterest.requireChapterEightShareMatches(ctx, properties,
                ctx.inputs().entered().purposeLoanInterest());
        List<TraceLine> lines = new ArrayList<>();
        HousePropertyInterest interest = new HousePropertyInterest(ctx, lines);
        List<PropertyIncome> incomes = new ArrayList<>();
        List<HousePropertyInterest.HouseInterest> interests = new ArrayList<>();
        Money head = Money.ZERO;
        for (int position = 0; position < properties.size(); position++) {
            HouseProperty property = properties.get(position);
            PropertyIncome income = income(ctx, t, position, property, lines);
            HousePropertyInterest.HouseInterest owed = interest.interestFor(position, property);
            incomes.add(income);
            interests.add(owed);
            head = head.plus(income.income()).minus(owed.deducted());
        }
        Money ownAllowed = interest.ownResidenceAllowed();
        head = head.minus(ownAllowed);
        return new NodeResult(new HousePropertyHead(head, figures(incomes, interests, ownAllowed)), lines);
    }

    /** One property's income and the figures Schedule HP shows for it, before interest. */
    private record PropertyIncome(Valuation valuation, Money ownShare, Money standardDeduction, Money arrears,
            Money income) {
    }

    /** Items 1a – 1c and 1e of Schedule HP. */
    private record Valuation(Money gross, Money unrealisedRent, Money localTaxes, Money annualValue) {
        static final Valuation NIL = new Valuation(Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO);
    }

    /**
     * Each property's figures, the own residences' limited interest apportioned to them by their interest before the
     * limit (W-093a, owner: "Apportion", D-658), the last of them taking what rounding leaves so the shares add up to
     * the amount allowed — and so the properties' income adds up to the head.
     */
    private static List<HousePropertyHead.PropertyFigures> figures(List<PropertyIncome> incomes,
            List<HousePropertyInterest.HouseInterest> interests, Money ownAllowed) {
        Money gathered = interests.stream().map(HousePropertyInterest.HouseInterest::ownResidenceBeforeLimit)
                .reduce(Money.ZERO, Money::plus);
        int lastOwn = -1;
        for (int position = 0; position < interests.size(); position++) {
            if (interests.get(position).ownResidenceBeforeLimit().isGreaterThan(Money.ZERO)) {
                lastOwn = position;
            }
        }
        List<HousePropertyHead.PropertyFigures> figures = new ArrayList<>();
        Money apportionedSoFar = Money.ZERO;
        for (int position = 0; position < incomes.size(); position++) {
            PropertyIncome income = incomes.get(position);
            Money before = interests.get(position).ownResidenceBeforeLimit();
            Money ownShare = Money.ZERO;
            if (position == lastOwn) {
                ownShare = ownAllowed.minus(apportionedSoFar);
            } else if (before.isGreaterThan(Money.ZERO)) {
                ownShare = ownAllowed.scaledBy(before, gathered);
            }
            apportionedSoFar = apportionedSoFar.plus(ownShare);
            Money interest = interests.get(position).deducted().plus(ownShare);
            Valuation valuation = income.valuation();
            figures.add(new HousePropertyHead.PropertyFigures(position, valuation.gross(), valuation.unrealisedRent(),
                    valuation.localTaxes(), valuation.annualValue(), income.ownShare(), income.standardDeduction(), interest,
                    income.arrears(), income.income().minus(interest)));
        }
        return figures;
    }

    /** One property's income: annual value less thirty per cent, arrears less thirty per cent, the share of it. */
    private static PropertyIncome income(NodeContext ctx, TemporalContext t, int position, HouseProperty property,
            List<TraceLine> lines) {
        Valuation valuation = annualValue(ctx, t, position, property, lines);
        Money annualValue = valuation.annualValue();
        Money allowance = TemporallyApportionedCap.apply(ctx.ruleOf(RuleSetIds.RS_HP_STANDARD_DEDUCTION), t,
                CapContext.of(ANNUAL_VALUE, annualValue)).value();
        lines.add(ctx.traceLine(lines.size() + 1, ctx.ruleIdOf(RuleSetIds.RS_HP_STANDARD_DEDUCTION), StepKind.DEDUCTION,
                        annualValue, allowance)
                .withLimitedBy("property " + position)
                .withReason(new Reason(ReasonCodes.HP_FOR_THIS_PROPERTY, Map.of())));
        Money income = annualValue.minus(allowance);
        if (property.arrearsReceived().isGreaterThan(Money.ZERO)) {
            Money deduction = TemporallyApportionedCap.apply(ctx.ruleOf(RuleSetIds.RS_HP_ARREARS), t,
                    CapContext.of(ARREARS, property.arrearsReceived())).value();
            lines.add(ctx.traceLine(lines.size() + 1, ctx.ruleIdOf(RuleSetIds.RS_HP_ARREARS), StepKind.INCOME,
                            property.arrearsReceived(), property.arrearsReceived().minus(deduction))
                    .withLimitedBy("property " + position + ": arrears less " + deduction)
                    .withReason(new Reason(ReasonCodes.HP_ARREARS_LESS, Map.of("deduction", new ReasonFact.MoneyFact(deduction)))));
            income = income.plus(property.arrearsReceived().minus(deduction));
        }
        Money ownShare = property.ownershipShare().of(annualValue);
        Money afterAllowance = property.ownershipShare().of(annualValue.minus(allowance));
        Money shareOfIncome = property.ownershipShare().of(income);
        return new PropertyIncome(valuation, ownShare, ownShare.minus(afterAllowance), shareOfIncome.minus(afterAllowance),
                shareOfIncome);
    }

    /**
     * S2 s.21(1)–(4), (6); 1961 s.23(1)–(2): nil for an own residence; else the higher of the expected letting value and
     * the rent — the rent where the property was let, vacant, and the rent fell below — less the local taxes paid. The
     * rent is net of what the owner cannot realise before either comparison (s.21(4); 1961 s.23(1) Explanation).
     */
    private static Valuation annualValue(NodeContext ctx, TemporalContext t, int position, HouseProperty property,
            List<TraceLine> lines) {
        if (isOwnResidence(ctx, property)) {
            lines.add(ctx.traceLine(lines.size() + 1, ctx.ruleIdOf(RuleSetIds.RS_HP_OWN_RESIDENCE), StepKind.MEASURE,
                            property.expectedLettingValue(), Money.ZERO)
                    .withLimitedBy("property " + position + ": the owner's own residence, nil")
                    .withReason(new Reason(ReasonCodes.HP_OWN_RESIDENCE_NIL, Map.of())));
            return Valuation.NIL;
        }
        Money expected = property.expectedLettingValue();
        Money rent = actualRent(ctx, t, position, property, lines);
        boolean let = property.occupancy() == HouseOccupancy.LET;
        Money gross = !let ? expected
                : property.vacantPartOfYear() && rent.isLessThan(expected) ? rent : Money.max(expected, rent);
        Money annualValue = gross.minus(property.localTaxesPaid());
        if (annualValue.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("Property " + position + ": local taxes of " + property.localTaxesPaid()
                    + " exceed its value of " + gross + ". The Act reduces the annual value by them but does not say what the standard"
                    + " deduction is on a negative one (s.22(1)(a); 1961 s.24(a)), and no circular or court has ruled on it,"
                    + " so it is not computed");
        }
        Money value = TemporallyApportionedCap.apply(ctx.ruleOf(RuleSetIds.RS_HP_ANNUAL_VALUE), t,
                CapContext.of(ANNUAL_VALUE, annualValue)).value();
        lines.add(ctx.traceLine(lines.size() + 1, ctx.ruleIdOf(RuleSetIds.RS_HP_ANNUAL_VALUE), StepKind.INCOME,
                        gross, value)
                .withLimitedBy("property " + position + ": " + (let ? "let, rent " + rent : "not let")
                        + ", expected " + expected + ", less local taxes " + property.localTaxesPaid())
                .withReason(let
                        ? new Reason(ReasonCodes.HP_ANNUAL_VALUE_LET, Map.of("rent", new ReasonFact.MoneyFact(rent), "expected", new ReasonFact.MoneyFact(expected), "taxes", new ReasonFact.MoneyFact(property.localTaxesPaid())))
                        : new Reason(ReasonCodes.HP_ANNUAL_VALUE_NOT_LET, Map.of("expected", new ReasonFact.MoneyFact(expected), "taxes", new ReasonFact.MoneyFact(property.localTaxesPaid())))));
        // Where the rent is the measure, the rent not realised is shown apart and added back to the gross (1a – 1b)
        Money unrealisedShown = let && gross.equals(rent) ? property.rentReceivable().minus(rent) : Money.ZERO;
        return new Valuation(gross.plus(unrealisedShown), unrealisedShown, property.localTaxesPaid(), value);
    }

    /** S2 s.21(4) with Rules 2026 r.21; 1961 s.23(1) Explanation with Rules 1962 r.4: the rent less what is unrealised. */
    private static Money actualRent(NodeContext ctx, TemporalContext t, int position, HouseProperty property,
            List<TraceLine> lines) {
        if (property.unrealisedRent().equals(Money.ZERO)) {
            return property.rentReceivable();
        }
        Money unrealised = TemporallyApportionedCap.apply(ctx.ruleOf(RuleSetIds.RS_HP_UNREALISED_RENT), t,
                CapContext.of(UNREALISED_RENT, property.unrealisedRent())).value();
        Money rent = property.rentReceivable().minus(unrealised);
        lines.add(ctx.traceLine(lines.size() + 1, ctx.ruleIdOf(RuleSetIds.RS_HP_UNREALISED_RENT), StepKind.MEASURE,
                        property.rentReceivable(), rent)
                .withLimitedBy("property " + position + ": less unrealised rent " + unrealised)
                .withReason(new Reason(ReasonCodes.HP_LESS_UNREALISED_RENT, Map.of("unrealised", new ReasonFact.MoneyFact(unrealised)))));
        return rent;
    }

    /** S2 s.21(7)(a); 1961 s.23(4)(a): only as many own residences as the row allows, until the election chooses. */
    private static void requireOwnResidencesWithinLimit(NodeContext ctx, TemporalContext t,
            List<HouseProperty> properties) {
        RuleVersion version = TemporallyApportionedCap.governingVersion(ctx.ruleOf(RuleSetIds.RS_HP_OWN_RESIDENCE), t);
        int limit = RuleDefinitions.require(version.definition(), OwnResidenceHouses.class, ctx.ruleIdOf(RuleSetIds.RS_HP_OWN_RESIDENCE))
                .houses();
        long ownResidences = properties.stream()
                .filter(property -> isOwnResidence(ctx, property))
                .count();
        if (ownResidences > limit) {
            throw new IllegalArgumentException(ownResidences + " houses are entered as own residences; the annual"
                    + " value is nil for only " + limit + " specified by the assessee (S2 s.21(7)(a); 1961"
                    + " s.23(4)(a)) — enter the others as not let");
        }
    }

    /**
     * Whether {@code HP-OWN-RESIDENCE} reaches the house: its annual value is nil, it counts against the row's houses,
     * and its interest is an own residence's (S2 s.21(6), s.22(2); W-157, D-355). {@code HouseElection} reads it here,
     * through the node (D-255).
     */
    public static boolean isOwnResidence(NodeContext ctx, HouseProperty house) {
        return RowReach.holdsFor(ctx, ctx.ruleOf(RuleSetIds.RS_HP_OWN_RESIDENCE), factsOf(house));
    }

    /** The facts the house rows read about one house. */
    static ItemFacts factsOf(HouseProperty house) {
        return ItemFacts.of(OCCUPANCY, house.occupancy().name());
    }
}
