package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.LifeInsurancePolicy;
import com.thiru.wealthlens.tax.engine.pipeline.ComponentSet;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.SalaryBases;
import com.thiru.wealthlens.tax.engine.rules.cap.AggregateOutcome;
import com.thiru.wealthlens.tax.engine.rules.cap.AggregateWithCeiling;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.component.ComponentKind;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.PremiumShareBands;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.ComponentCodes;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * s.123 — the Schedule XV sums under one ceiling, each life policy's premium first within its share of the sum
 * assured (para 2) and a Government deferred annuity on Government pay (para 1(c)), for {@link ChapterEightNode}
 * (S2 s.123, Schedule XV; D-130, D-134, D-154).
 */
final class ScheduleXvDeduction {

    private static final BaseId SALARY = new BaseId("SALARY");
    private static final BaseId GOVERNMENT_SALARY = new BaseId("GOVERNMENT_SALARY");

    /** The employment's employer kind — what {@code DED-SCHEDULE-XV-GOVERNMENT-SALARY} reads (W-156d, D-349). */
    private static final ItemFactId EMPLOYER_KIND = new ItemFactId("employer.kind");

    private ScheduleXvDeduction() {
    }

    /**
     * The premium measures, then the s.123 line, added to {@code lines}. Own NPS arrives net of what s.124(3) claimed first
     * ({@link PensionDeduction#ownClaim}; W-114d), so what the pension sub-cap leaves here is deducted nowhere.
     */
    static void lines(NodeContext ctx, List<LifeInsurancePolicy> policies, Map<ComponentCode, Money> paid,
            List<TraceLine> lines) {
        premiums(ctx, policies, paid, lines);
        scheduleXv(ctx, paid, lines);
    }

    /**
     * Schedule XV para 2: each policy's premium counts up to its band's share of the actual capital sum assured — a
     * measure line per policy; the qualifying total is the life insurance contribution to s.123. In a regime the row
     * does not apply in, the premiums go to s.123 as paid, for its nil line.
     */
    private static void premiums(NodeContext ctx, List<LifeInsurancePolicy> policies, Map<ComponentCode, Money> paid,
            List<TraceLine> lines) {
        if (policies.isEmpty()) {
            return;
        }
        RuleVersion version = version(ctx, ctx.ruleIdOf(RuleSetIds.RS_DED_PREMIUM_SHARE));
        if (!ctx.inRegime(ctx.ruleIdOf(RuleSetIds.RS_DED_PREMIUM_SHARE), version).applies()) {
            policies.forEach(policy -> paid.merge(ComponentCodes.LIFE_INSURANCE_PREMIUM, policy.premiumPaid(),
                    Money::plus));
            return;
        }
        PremiumShareBands bands = bands(ctx, version);
        for (LifeInsurancePolicy policy : policies) {
            PremiumShareBands.Band band = bands.bandFor(policy.issuedOn(), policy.coversDisabilityOrSpecifiedDisease());
            Money share = band.share().of(policy.actualCapitalSumAssured());
            Money counted = Money.min(policy.premiumPaid(), share);
            lines.add(TraceLine.of(lines.size() + 1, NodeIds.CHAPTERVIII, ctx.ruleIdOf(RuleSetIds.RS_DED_PREMIUM_SHARE), StepKind.MEASURE,
                            MoneyValue.of(policy.premiumPaid()), MoneyValue.of(counted), version.provenance())
                    .withLimitedBy(band.share().asPercentLabel() + " of the sum assured " + policy.actualCapitalSumAssured()
                            + ", a policy issued " + policy.issuedOn())
                    .withReason(new Reason(ReasonCodes.PREMIUM_SHARE_OF_SUM_ASSURED, Map.of(
                            "share", new ReasonFact.ShareFact(band.share()),
                            "sumAssured", new ReasonFact.MoneyFact(policy.actualCapitalSumAssured())))));
            paid.merge(ComponentCodes.LIFE_INSURANCE_PREMIUM, counted, Money::plus);
        }
    }

    private static PremiumShareBands bands(NodeContext ctx, RuleVersion version) {
        RuleId ruleId = ctx.ruleIdOf(RuleSetIds.RS_DED_PREMIUM_SHARE);
        return RuleDefinitions.require(version.definition(), PremiumShareBands.class, ruleId);
    }

    /** s.123: the Schedule XV sums under one ceiling. */
    private static void scheduleXv(NodeContext ctx, Map<ComponentCode, Money> paid, List<TraceLine> lines) {
        RuleVersion version = version(ctx, ctx.ruleIdOf(RuleSetIds.RS_DED_SCHEDULE_XV));
        AggregateWithCeiling cap = (AggregateWithCeiling) version.cap().orElseThrow();
        Map<ComponentCode, Money> contributions = new LinkedHashMap<>();
        cap.contributors().forEach(code -> contributions.put(code, paid.getOrDefault(code, Money.ZERO)));
        Money entered = contributions.values().stream().reduce(Money.ZERO, Money::plus);
        if (!entered.isGreaterThan(Money.ZERO)) {
            return;
        }
        if (!ctx.inRegime(ctx.ruleIdOf(RuleSetIds.RS_DED_SCHEDULE_XV), version).applies()) {
            lines.add(nil(ctx, lines, ctx.ruleIdOf(RuleSetIds.RS_DED_SCHEDULE_XV), version, entered));
            return;
        }
        SalaryBases bases = ctx.get(NodeIds.SALARY_BASE, SalaryBases.class);
        Money salary = Money.ZERO;
        for (int employment = 0; employment < ctx.inputs().entered().employments().size(); employment++) {
            salary = salary.plus(bases.of(ctx.pack().ruleSet(RuleSetIds.RS_SAL_SALARY_FOR_EMPLOYEE_PENSION), employment));
        }
        AggregateOutcome outcome = cap.applyDetailed(new CapContext(
                Map.of(SALARY, salary, GOVERNMENT_SALARY, governmentSalary(ctx)), contributions, Map.of()));
        lines.add(TraceLine.of(lines.size() + 1, NodeIds.CHAPTERVIII, ctx.ruleIdOf(RuleSetIds.RS_DED_SCHEDULE_XV), StepKind.DEDUCTION,
                        MoneyValue.of(outcome.aggregate()), MoneyValue.of(outcome.allowed()), version.provenance())
                .withCapResult(outcome.asCapResult()));
    }

    /**
     * The salary Schedule XV para 1(c)'s twenty per cent is measured on: what the Government employments pay in money
     * under "Salaries" — their pay lines, not perquisites (OQ-16; D-154).
     */
    private static Money governmentSalary(NodeContext ctx) {
        List<Employment> employments = ctx.inputs().entered().employments();
        RuleRow government = ctx.ruleOf(RuleSetIds.RS_DED_SCHEDULE_XV_GOVERNMENT_SALARY);
        return ctx.get(NodeIds.INPUTS_COMPONENTS, ComponentSet.class).in(HeadCode.SALARIES).stream()
                .filter(line -> RowReach.holdsFor(ctx, government, employerOf(employments.get(line.employment()))))
                .filter(line -> ctx.pack().component(line.code()).kind() == ComponentKind.SALARY)
                .map(ComponentSet.Line::amount)
                .reduce(Money.ZERO, Money::plus);
    }

    /**
     * Schedule XV para 1(c) is a deduction from salary "payable by or on behalf of the Government" (D-154): a pay line
     * whose sub-cap is measured on the Government salary must come from an employment the Government-salary row
     * reaches (W-156d, D-349).
     */
    static void requireGovernmentEmployment(NodeContext ctx, List<ComponentSet.Line> payLines) {
        List<Employment> employments = ctx.inputs().entered().employments();
        RuleRow government = ctx.ruleOf(RuleSetIds.RS_DED_SCHEDULE_XV_GOVERNMENT_SALARY);
        AggregateWithCeiling cap = (AggregateWithCeiling) version(ctx, ctx.ruleIdOf(RuleSetIds.RS_DED_SCHEDULE_XV))
                .cap().orElseThrow();
        Set<ComponentCode> fromGovernmentSalary = cap.subCaps().entrySet().stream()
                .filter(subCap -> subCap.getValue().amountsRead().contains(GOVERNMENT_SALARY))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        for (ComponentSet.Line line : payLines) {
            Employment employment = employments.get(line.employment());
            if (fromGovernmentSalary.contains(line.code())
                    && !RowReach.holdsFor(ctx, government, employerOf(employment))) {
                throw new IllegalArgumentException(line.code() + " is measured on the Government salary, but"
                        + " employment " + line.employment() + " (" + employment.employerKind() + ") is not reached by "
                        + government.id());
            }
        }
    }

    private static ItemFacts employerOf(Employment employment) {
        return ItemFacts.of(EMPLOYER_KIND, employment.employerKind().name());
    }

    private static TraceLine nil(NodeContext ctx, List<TraceLine> lines, RuleId row, RuleVersion version,
            Money entered) {
        return TraceLine.of(lines.size() + 1, NodeIds.CHAPTERVIII, row, StepKind.DEDUCTION, MoneyValue.of(entered),
                        MoneyValue.of(Money.ZERO), version.provenance())
                .withRegimeVerdict(ctx.inRegime(row, version));
    }

    private static RuleVersion version(NodeContext ctx, RuleId row) {
        return TemporallyApportionedCap.governingVersion(ctx.rule(row), ctx.inputs().temporal());
    }
}
