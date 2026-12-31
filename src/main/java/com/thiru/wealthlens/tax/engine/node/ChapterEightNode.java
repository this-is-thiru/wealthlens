package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.EmployerFundContribution;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.input.LifeInsurancePolicy;
import com.thiru.wealthlens.tax.engine.input.QualifyingPayment;
import com.thiru.wealthlens.tax.engine.pipeline.ComponentSet;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.component.ComponentDefinition;
import com.thiru.wealthlens.tax.engine.rules.component.ComponentKind;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.generated.ComponentCodes;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The Chapter VIII deductions, nine in all: first the s.123 family ({@link ScheduleXvDeduction}) and the pension scheme
 * ({@link PensionDeduction}) (S2 ss.122–124, Schedule XV; {@code DR 06} G2.2; D-130, D-132), then the sections listed below.
 *
 * <p>In order, because each reads the one before: each life policy's premium within its share of the sum assured
 * (Schedule XV para 2), as a measure; the Schedule XV sums under one ceiling, the employee's pension
 * contribution sub-capped first; what that sub-cap left, with a minor's deposit, under s.124(3)–(4) — never the same
 * amount twice (s.124(5), (10)); the employer's pension contribution by employer and regime (s.124(1)–(2)); then all
 * of it within gross total income (s.122(2)). Every base here is gross total income less the capital gains charged at
 * special rates, which no Chapter VIII deduction may reach (s.196(4), s.197(5), s.198(6); D-244). A row the regime excludes, with something entered for it, gives a nil
 * line naming the regime. TY 2025-26 has these rows under the 1961 Act (ss.80C, 80CCC, 80CCD, 80CCE, 80A(2); D-144);
 * a section whose 1961 rows are not built yet is refused naming its item.
 * Then s.126, health insurance and medical expenditure ({@link HealthInsuranceDeduction}; D-136); and s.154, s.127
 * and s.128 ({@link DisabilityDeduction}; D-138); s.129–132, loan interest ({@link LoanInterestDeduction}; D-139); s.125,
 * the Agniveer Corpus Fund ({@link AgniveerDeduction}; D-140); s.153, deposit interest, in both years
 * ({@link DepositInterestDeduction}; D-195); s.133, donations, on adjusted gross total income —
 * gross total income less the rest, held within it ({@link DonationDeduction}; D-142); last, s.134, rent paid, on
 * total income before it — the same, less s.133 too ({@link RentPaidDeduction}; D-141). Each section's base holds the
 * other, so they are in that order, which meets both sections' words unless s.133's qualifying limit binds; with rent
 * claimed as well, that is refused (OQ-23). The other deductions are later items (W-075a3).
 */
public final class ChapterEightNode implements ComputationNode {

    private static final BaseId GROSS_TOTAL_INCOME = new BaseId("GROSS_TOTAL_INCOME");
    private static final Set<RuleSetId> PAYMENT_ROWS = Set.of(RuleSetIds.RS_DED_SCHEDULE_XV, RuleSetIds.RS_DED_NPS_OWN);
    private static final Set<RuleSetId> INVESTMENT_RULES = Set.of(RuleSetIds.RS_DED_SCHEDULE_XV,
            RuleSetIds.RS_DED_NPS_OWN, RuleSetIds.RS_DED_NPS_EMPLOYER,
            RuleSetIds.RS_DED_PREMIUM_SHARE, RuleSetIds.RS_DED_SCHEDULE_XV_GOVERNMENT_SALARY);

    @Override
    public NodeId produces() {
        return NodeIds.CHAPTERVIII;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of(NodeIds.GTI, NodeIds.SETOFF, NodeIds.OTHERSOURCES_INCOME, NodeIds.INPUTS_COMPONENTS, NodeIds.SALARY_BASE);
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        Set<RuleSetId> rules = new HashSet<>(INVESTMENT_RULES);
        rules.add(RuleSetIds.RS_DED_WITHIN_GROSS_TOTAL);
        rules.add(RuleSetIds.RS_RATE_CG_SPECIAL);
        rules.addAll(HealthInsuranceDeduction.RULES);
        rules.addAll(DisabilityDeduction.RULES);
        rules.addAll(LoanInterestDeduction.RULES);
        rules.addAll(AgniveerDeduction.RULES);
        rules.addAll(DepositInterestDeduction.RULES);
        rules.addAll(DonationDeduction.RULES);
        rules.addAll(RentPaidDeduction.RULES);
        return Set.copyOf(rules);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        List<ComponentSet.Line> payLines = payLines(ctx);
        List<QualifyingPayment> payments = ctx.inputs().entered().qualifyingPayments();
        List<EmployerFundContribution> employerPension = PensionDeduction.employerContributions(ctx);
        List<LifeInsurancePolicy> policies = ctx.inputs().entered().lifeInsurancePolicies();
        boolean investmentsEntered = !(payLines.isEmpty() && payments.isEmpty() && employerPension.isEmpty()
                && policies.isEmpty());
        if (!investmentsEntered && !sectionFactsEntered(ctx)) {
            return NodeResult.untraced(MoneyValue.of(Money.ZERO));
        }
        requireRowsThisYear(ctx, investmentsEntered);
        ScheduleXvDeduction.requireGovernmentEmployment(ctx, payLines);
        Map<ComponentCode, Money> paid = paid(ctx, payLines, payments);
        List<TraceLine> lines = new ArrayList<>();
        Money minorDeposit = paid.getOrDefault(ComponentCodes.NPS_MINOR_DEPOSIT, Money.ZERO);
        Money ownClaim = PensionDeduction.ownClaim(ctx, paid.getOrDefault(ComponentCodes.EMPLOYEE_NPS, Money.ZERO),
                minorDeposit);
        paid.computeIfPresent(ComponentCodes.EMPLOYEE_NPS, (code, amount) -> amount.minus(ownClaim));
        ScheduleXvDeduction.lines(ctx, policies, paid, lines);
        PensionDeduction.lines(ctx, ownClaim, minorDeposit, employerPension, lines);
        lines.addAll(HealthInsuranceDeduction.lines(ctx, lines.size() + 1));
        lines.addAll(DisabilityDeduction.lines(ctx, lines.size() + 1));
        lines.addAll(LoanInterestDeduction.lines(ctx, lines.size() + 1));
        lines.addAll(AgniveerDeduction.lines(ctx, lines.size() + 1));
        lines.addAll(DepositInterestDeduction.lines(ctx, lines.size() + 1));
        DonationDeduction.Outcome donations = DonationDeduction.lines(ctx, totalIncomeBefore(ctx, lines),
                lines.size() + 1);
        if (donations.qualifyingLimitBound() && RentPaidDeduction.entered(ctx)) {
            throw new IllegalArgumentException("s.133's qualifying limit binds and s.134 is claimed: adjusted gross total"
                    + " income is net of s.134 and s.134's base is net of s.133, so neither can be worked first"
                    + " (OQ-23); refused rather than guessed (D-142)");
        }
        lines.addAll(donations.lines());
        RentPaidDeduction.line(ctx, totalIncomeBefore(ctx, lines), lines.size() + 1).ifPresent(lines::add);
        return withinGrossTotal(ctx, lines);
    }

    /** Whether anything s.125–134, s.153 or s.154 reads is entered — the sections after the s.123 family. */
    private static boolean sectionFactsEntered(NodeContext ctx) {
        return !ctx.inputs().entered().healthPayments().isEmpty()
                || !ctx.inputs().entered().disabledDependantSupport().isEmpty()
                || !ctx.inputs().entered().specifiedDiseaseTreatment().isEmpty()
                || !ctx.inputs().entered().educationLoanInterest().isEmpty()
                || !ctx.inputs().entered().purposeLoanInterest().isEmpty()
                || AgniveerDeduction.entered(ctx)
                || DepositInterestDeduction.entered(ctx)
                || DonationDeduction.entered(ctx)
                || RentPaidDeduction.entered(ctx)
                || certifiedDisabled(ctx);
    }

    /** Whether the assessee is certified disabled — s.154 applies with nothing entered. */
    private static boolean certifiedDisabled(NodeContext ctx) {
        return ctx.inputs().assessee() instanceof Individual individual && individual.disability().isPresent();
    }

    /** The pay lines that feed a Chapter VIII row — the employee's own contributions withheld from pay. */
    private static List<ComponentSet.Line> payLines(NodeContext ctx) {
        return ctx.get(NodeIds.INPUTS_COMPONENTS, ComponentSet.class).in(HeadCode.SALARIES).stream()
                .filter(line -> !Collections.disjoint(ctx.pack().components().get(line.code()).feedsInto(),
                        ctx.pack().membersOf(PAYMENT_ROWS)))
                .toList();
    }

    /**
     * Each section with something entered needs its rows in this year's pack; TY 2025-26 gains them section by section
     * (W-075d1–d5), so a section not yet there is refused naming the item that adds it (D-144).
     */
    private static void requireRowsThisYear(NodeContext ctx, boolean investmentsEntered) {
        requireRows(ctx, investmentsEntered, INVESTMENT_RULES, "W-075d1");
        requireRows(ctx, !ctx.inputs().entered().healthPayments().isEmpty(), HealthInsuranceDeduction.RULES, "W-075d2");
        requireRows(ctx, !ctx.inputs().entered().disabledDependantSupport().isEmpty()
                || !ctx.inputs().entered().specifiedDiseaseTreatment().isEmpty() || certifiedDisabled(ctx),
                DisabilityDeduction.RULES, "W-075d3");
        requireRows(ctx, !ctx.inputs().entered().educationLoanInterest().isEmpty()
                || !ctx.inputs().entered().purposeLoanInterest().isEmpty(), LoanInterestDeduction.RULES, "W-075d4");
        requireRows(ctx, AgniveerDeduction.entered(ctx), AgniveerDeduction.RULES, "W-075d5");
        requireRows(ctx, DonationDeduction.entered(ctx), DonationDeduction.RULES, "W-075d5");
        requireRows(ctx, RentPaidDeduction.entered(ctx), RentPaidDeduction.RULES, "W-075d5");
    }

    /** Each set, and the gross-total limit's, holds a row this year: a set with none is a deduction not yet built. */
    private static void requireRows(NodeContext ctx, boolean entered, Set<RuleSetId> sets, String item) {
        boolean held = Stream.concat(sets.stream(), Stream.of(RuleSetIds.RS_DED_WITHIN_GROSS_TOTAL))
                .allMatch(set -> !ctx.pack().ruleSet(set).members().isEmpty());
        if (entered && !held) {
            throw new IllegalArgumentException("What was entered needs Chapter VIII rows the "
                    + ctx.inputs().taxYear().label() + " rule pack does not hold yet (" + item + ", D-144); it cannot"
                    + " be computed for this year");
        }
    }

    /** Every amount paid, by code: the pay lines and the qualifying payments, each a live qualifying payment code. */
    private static Map<ComponentCode, Money> paid(NodeContext ctx, List<ComponentSet.Line> payLines,
            List<QualifyingPayment> payments) {
        Map<ComponentCode, Money> paid = new LinkedHashMap<>();
        payLines.forEach(line -> paid.merge(line.code(), line.amount(), Money::plus));
        for (QualifyingPayment payment : payments) {
            ComponentDefinition definition = ctx.pack().components().get(payment.code());
            if (payment.code().equals(ComponentCodes.LIFE_INSURANCE_PREMIUM)) {
                throw new IllegalArgumentException("A life insurance premium is entered with its policy — the sum"
                        + " assured, issue date and whom it covers decide how much counts (Schedule XV para 2; D-134)");
            }
            if (definition == null || !definition.lifecycle().isLiveIn(ctx.inputs().taxYear())
                    || definition.kind() != ComponentKind.QUALIFYING_PAYMENT) {
                throw new IllegalArgumentException(payment.code() + " is not a qualifying payment in the "
                        + ctx.inputs().taxYear().label() + " registry; a payment is entered under its Schedule XV"
                        + " or s.124 code (D-132)");
            }
            paid.merge(payment.code(), payment.amount(), Money::plus);
        }
        return paid;
    }

    /**
     * Gross total income less the deductions so far, held within it — s.133(7)(a)'s adjusted gross total income
     * before s.133, s.134(5)'s total income before s.134 after it.
     */
    private static Money totalIncomeBefore(NodeContext ctx, List<TraceLine> lines) {
        Money grossTotal = grossTotalForDeductions(ctx);
        return grossTotal.minus(Money.min(deducted(lines), grossTotal));
    }

    private static Money deducted(List<TraceLine> lines) {
        return lines.stream()
                .filter(line -> line.kind() == StepKind.DEDUCTION)
                .map(line -> ((MoneyValue) line.out()).asMoney())
                .reduce(Money.ZERO, Money::plus);
    }

    /** s.122(2): the deductions together never exceed gross total income; a line only where that binds. */
    private static NodeResult withinGrossTotal(NodeContext ctx, List<TraceLine> lines) {
        if (lines.isEmpty()) {
            return NodeResult.untraced(MoneyValue.of(Money.ZERO));
        }
        Money total = deducted(lines);
        Money grossTotal = grossTotalForDeductions(ctx);
        Money limit = TemporallyApportionedCap.apply(ctx.ruleOf(RuleSetIds.RS_DED_WITHIN_GROSS_TOTAL), ctx.inputs().temporal(),
                CapContext.of(GROSS_TOTAL_INCOME, grossTotal)).value();
        if (!total.isGreaterThan(limit)) {
            return new NodeResult(MoneyValue.of(total), lines);
        }
        List<TraceLine> capped = new ArrayList<>(lines);
        capped.add(TraceLine.of(capped.size() + 1, NodeIds.CHAPTERVIII, ctx.ruleIdOf(RuleSetIds.RS_DED_WITHIN_GROSS_TOTAL),
                        StepKind.DEDUCTION, MoneyValue.of(total), MoneyValue.of(limit),
                        version(ctx, ctx.ruleIdOf(RuleSetIds.RS_DED_WITHIN_GROSS_TOTAL)).provenance())
                .withLimitedBy(grossTotalLabel(ctx, grossTotal))
                .withReason(grossTotalReason(ctx)));
        return new NodeResult(MoneyValue.of(limit), capped);
    }

    /**
     * Gross total income as Chapter VIII reads it: less the capital gains charged at special rates, "as if the gross
     * total income as so reduced were the gross total income" (S2 s.196(4), s.197(5), s.198(6); 1961 ss.111A(2),
     * 112(2), 112A(5); D-244) — for every base here, the s.122(2) ceiling and s.133's and s.134's alike.
     */
    private static Money grossTotalForDeductions(NodeContext ctx) {
        Money grossTotal = ctx.get(NodeIds.GTI, MoneyValue.class).asMoney().floorAtZero();
        return grossTotal.minus(specialRateGains(ctx)).floorAtZero();
    }

    private static Money specialRateGains(NodeContext ctx) {
        return TaxByBasisNode.atSpecialRates(ctx, ctx.get(NodeIds.SETOFF, HeadsAfterSetOff.class));
    }

    /** The same as {@link #grossTotalLabel} as facts: the special-rate gains left out, where there are any. */
    private static Reason grossTotalReason(NodeContext ctx) {
        Money special = specialRateGains(ctx);
        return special.isGreaterThan(Money.ZERO)
                ? new Reason(ReasonCodes.GROSS_TOTAL_LESS_SPECIAL_GAINS, Map.of("gains", new ReasonFact.MoneyFact(special)))
                : new Reason(ReasonCodes.DEDUCTIONS_WITHIN_INCOME, Map.of());
    }

    private static String grossTotalLabel(NodeContext ctx, Money grossTotal) {
        Money special = specialRateGains(ctx);
        return special.isGreaterThan(Money.ZERO)
                ? "gross total income less the capital gains at special rates (" + special + ", "
                        + ctx.pack().ruleSet(RuleSetIds.RS_RATE_CG_SPECIAL).members().stream().map(RuleId::value)
                                .sorted().toList() + ") "
                        + grossTotal
                : "gross total income " + grossTotal;
    }

    private static RuleVersion version(NodeContext ctx, RuleId row) {
        return TemporallyApportionedCap.governingVersion(ctx.rule(row), ctx.inputs().temporal());
    }
}
