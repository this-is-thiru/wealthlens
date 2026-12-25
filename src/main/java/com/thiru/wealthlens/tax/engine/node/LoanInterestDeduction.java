package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.EducationLoanInterest;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.input.PurposeLoanInterest;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.definition.SanctionedLoanLimit;
import com.thiru.wealthlens.tax.engine.rules.definition.TaxYearSpan;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * s.129–132 — interest on an education loan, a first-home loan and an electric-vehicle loan — for
 * {@link ChapterEightNode} (S2; D-139). A line per loan: the whole education-loan interest within its run of years;
 * a house or vehicle loan's interest within its section's limit where every condition of its loan holds, else nil
 * with the first that fails. A house loan is tried under s.130 first, under s.131 only where s.130 fails (s.131(1)).
 *
 * <p>Each section limits the individual's deduction for the year, not each loan's (s.130(2), s.131(1), s.132(3); 1961
 * s.80EE(2), s.80EEA(2), s.80EEB(2)), so a row's loans share its limit, in the order entered (W-491, D-1287).
 */
final class LoanInterestDeduction {

    /** The loan's purpose — the {@code LoanPurpose} name — which the purpose rows read (W-156d, D-349). */
    private static final ItemFactId PURPOSE = new ItemFactId("loan.purpose");

    static final Set<RuleSetId> RULES = Set.of(RuleSetIds.RS_DED_EDUCATION_LOAN, RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER,
            RuleSetIds.RS_DED_HOUSE_LOAN, RuleSetIds.RS_DED_ELECTRIC_VEHICLE_LOAN);

    private LoanInterestDeduction() {
    }

    /** The lines, numbered from {@code firstSequence}; none where no loan is entered. */
    static List<TraceLine> lines(NodeContext ctx, int firstSequence) {
        List<EducationLoanInterest> education = ctx.inputs().entered().educationLoanInterest();
        List<PurposeLoanInterest> loans = ctx.inputs().entered().purposeLoanInterest();
        if (education.isEmpty() && loans.isEmpty()) {
            return List.of();
        }
        if (!(ctx.inputs().assessee() instanceof Individual)) {
            throw new IllegalArgumentException("s.129–132 are an individual's deductions (D-139)");
        }
        requireOneHouseSection(ctx, loans);
        List<TraceLine> lines = new ArrayList<>();
        for (EducationLoanInterest loan : education) {
            lines.add(education(ctx, loan, firstSequence + lines.size()));
        }
        Map<RuleId, Money> taken = new HashMap<>();
        for (PurposeLoanInterest loan : loans) {
            lines.add(purpose(ctx, loan, firstSequence + lines.size(), taken));
        }
        return lines;
    }

    /**
     * What s.130 and s.131 allow for the year, priced as {@link #lines} prices it, so the house-property bar (s.130(4),
     * s.131(3); 1961 s.80EE(4), s.80EEA(4)) leaves out exactly what Chapter VIII deducts (W-516, D-1290).
     */
    static Money houseLoanInterestAllowed(NodeContext ctx) {
        Set<RuleId> house = Set.of(ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER),
                ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN));
        return lines(ctx, 1).stream().filter(line -> house.contains(line.rule())).map(line -> line.out().asMoney())
                .reduce(Money.ZERO, Money::plus);
    }

    /**
     * s.131(1) (1961 s.80EEA(1)) is for "an individual not eligible to claim deduction under section 130": whether one
     * loan meeting s.130 bars another that meets only s.131 is not ruled, so the pair is refused rather than guessed
     * (D-1287). Only where the rows apply in the regime: elsewhere both lines are nil whatever the reading.
     */
    private static void requireOneHouseSection(NodeContext ctx, List<PurposeLoanInterest> loans) {
        RuleId earlier = ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER);
        RuleId later = ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN);
        if (!applies(ctx, earlier, version(ctx, earlier))) {
            return;
        }
        List<Integer> meetsEarlier = new ArrayList<>();
        List<Integer> meetsOnlyLater = new ArrayList<>();
        for (int position = 1; position <= loans.size(); position++) {
            PurposeLoanInterest loan = loans.get(position - 1);
            if (!isHouseLoan(ctx, loan)) {
                continue;
            }
            if (failure(sanctionLimit(ctx, earlier), loan).isEmpty()) {
                meetsEarlier.add(position);
            } else if (failure(sanctionLimit(ctx, later), loan).isEmpty()) {
                meetsOnlyLater.add(position);
            }
        }
        if (!meetsEarlier.isEmpty() && !meetsOnlyLater.isEmpty()) {
            throw new IllegalArgumentException("House loan " + meetsEarlier.getFirst() + " meets " + earlier
                    + "'s conditions and house loan " + meetsOnlyLater.getFirst() + " meets only " + later + "'s, which is"
                    + " for an individual \"not eligible to claim deduction under\" the first; whether one qualifying"
                    + " loan bars the other is not ruled, so the pair is refused rather than guessed (D-1287)");
        }
    }

    private static boolean isHouseLoan(NodeContext ctx, PurposeLoanInterest loan) {
        ItemFacts purpose = ItemFacts.of(PURPOSE, loan.purpose().name());
        return !RowReach.holdsFor(ctx, ctx.rule(ctx.ruleIdOf(RuleSetIds.RS_DED_ELECTRIC_VEHICLE_LOAN)), purpose)
                && RowReach.holdsFor(ctx, ctx.rule(ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER)), purpose)
                && RowReach.holdsFor(ctx, ctx.rule(ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN)), purpose);
    }

    private static SanctionedLoanLimit sanctionLimit(NodeContext ctx, RuleId row) {
        return RuleDefinitions.require(version(ctx, row).definition(), SanctionedLoanLimit.class, row);
    }

    /** s.129: the whole interest, in the initial tax year and the span of years after it. */
    private static TraceLine education(NodeContext ctx, EducationLoanInterest loan, int sequence) {
        RuleVersion version = version(ctx, ctx.ruleIdOf(RuleSetIds.RS_DED_EDUCATION_LOAN));
        Money interest = loan.interestPaid();
        if (!applies(ctx, ctx.ruleIdOf(RuleSetIds.RS_DED_EDUCATION_LOAN), version)) {
            return ctx.traceLine(sequence, ctx.ruleIdOf(RuleSetIds.RS_DED_EDUCATION_LOAN), StepKind.DEDUCTION,
                            interest, Money.ZERO)
                    .withRegimeVerdict(ctx.inRegime(ctx.ruleIdOf(RuleSetIds.RS_DED_EDUCATION_LOAN), version));
        }
        TaxYearSpan span = RuleDefinitions.require(version.definition(), TaxYearSpan.class,
                ctx.ruleIdOf(RuleSetIds.RS_DED_EDUCATION_LOAN));
        if (!span.holds(loan.initialTaxYear(), ctx.inputs().taxYear())) {
            return ctx.traceLine(sequence, ctx.ruleIdOf(RuleSetIds.RS_DED_EDUCATION_LOAN), StepKind.DEDUCTION,
                            interest, Money.ZERO)
                    .withLimitedBy("outside the initial"
                    + " tax year " + loan.initialTaxYear().label() + " and the " + span.succeedingYears() + " after it")
                    .withReason(new Reason(ReasonCodes.EDUCATION_LOAN_OUTSIDE_YEARS, Map.of(
                            "initial", new ReasonFact.TaxYearFact(loan.initialTaxYear()),
                            "years", new ReasonFact.CountFact(span.succeedingYears()))));
        }
        return ctx.traceLine(sequence, ctx.ruleIdOf(RuleSetIds.RS_DED_EDUCATION_LOAN), StepKind.DEDUCTION,
                        interest, interest)
                .withLimitedBy("the interest paid")
                .withReason(new Reason(ReasonCodes.ALL_DEDUCTED, Map.of()));
    }

    /**
     * s.130–132: a vehicle loan under s.132; a house loan under s.130, else s.131 — which purpose each row takes is its
     * own condition (W-156d, D-349).
     */
    private static TraceLine purpose(NodeContext ctx, PurposeLoanInterest loan, int sequence,
            Map<RuleId, Money> taken) {
        ItemFacts purpose = ItemFacts.of(PURPOSE, loan.purpose().name());
        RuleId vehicle = ctx.ruleIdOf(RuleSetIds.RS_DED_ELECTRIC_VEHICLE_LOAN);
        if (RowReach.holdsFor(ctx, ctx.rule(vehicle), purpose)) {
            return limited(ctx, loan, vehicle, sequence, taken);
        }
        List<RuleId> house = List.of(ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER),
                ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN));
        if (!house.stream().allMatch(row -> RowReach.holdsFor(ctx, ctx.rule(row), purpose))) {
            throw new IllegalArgumentException("A loan for " + loan.purpose() + " is reached by neither " + vehicle
                    + " nor " + house);
        }
        Optional<String> earlier = failure(sanctionLimit(ctx, ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER)), loan);
        return limited(ctx, loan, earlier.isEmpty() ? ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER) : ctx.ruleIdOf(RuleSetIds.RS_DED_HOUSE_LOAN),
                sequence, taken);
    }

    /** One loan within what is left of its row's limit for the year; {@code taken} records what each row has given. */
    private static TraceLine limited(NodeContext ctx, PurposeLoanInterest loan, RuleId row, int sequence,
            Map<RuleId, Money> taken) {
        RuleVersion version = version(ctx, row);
        Money interest = loan.interestPayable();
        if (!applies(ctx, row, version)) {
            return ctx.traceLine(sequence, row, StepKind.DEDUCTION, interest, Money.ZERO)
                    .withRegimeVerdict(ctx.inRegime(row, version));
        }
        SanctionedLoanLimit limit = RuleDefinitions.require(version.definition(), SanctionedLoanLimit.class, row);
        Optional<String> failed = failure(limit, loan);
        if (failed.isPresent()) {
            return ctx.traceLine(sequence, row, StepKind.DEDUCTION, interest, Money.ZERO).withLimitedBy(failed.get())
                    .withReason(new Reason(ReasonCodes.LOAN_SANCTION_CONDITION_NOT_MET, Map.of()));
        }
        Money before = taken.getOrDefault(row, Money.ZERO);
        Money left = limit.limit().isGreaterThan(before) ? limit.limit().minus(before) : Money.ZERO;
        Money allowed = Money.min(interest, left);
        taken.put(row, before.plus(allowed));
        String bound = before.equals(Money.ZERO) ? "the limit " + limit.limit()
                : "the limit " + limit.limit() + " for the year, " + before + " taken by the loans before it";
        return ctx.traceLine(sequence, row, StepKind.DEDUCTION, interest, allowed)
                .withLimitedBy(allowed.isLessThan(interest) ? bound : "the interest payable")
                .withReason(new Reason(allowed.isLessThan(interest) ? ReasonCodes.DEDUCTION_LIMITED
                        : ReasonCodes.DEDUCTED_IN_FULL, Map.of("limit", new ReasonFact.MoneyFact(left))));
    }

    /** The first of the loan's conditions that fails, if any. */
    private static Optional<String> failure(SanctionedLoanLimit limit, PurposeLoanInterest loan) {
        if (loan.sanctionedOn().isBefore(limit.sanctionedFrom()) || loan.sanctionedOn().isAfter(limit.sanctionedTo())) {
            return Optional.of("sanctioned " + loan.sanctionedOn() + ", outside " + limit.sanctionedFrom() + " to "
                    + limit.sanctionedTo());
        }
        if (limit.maxAmountSanctioned().filter(max -> loan.amountSanctioned().isGreaterThan(max)).isPresent()) {
            return Optional.of("loan sanctioned " + loan.amountSanctioned() + ", above "
                    + limit.maxAmountSanctioned().get());
        }
        Optional<String> value = withinValue("value of the house", limit.maxPropertyValue(), loan.propertyValue());
        if (value.isPresent()) {
            return value;
        }
        Optional<String> stampDuty = withinValue("stamp duty value", limit.maxStampDutyValue(), loan.stampDutyValue());
        if (stampDuty.isPresent()) {
            return stampDuty;
        }
        if (limit.requiresNoHouseOwned() && loan.ownedResidentialHouseOnSanction()) {
            return Optional.of("a residential house was owned on the date of sanction");
        }
        return Optional.empty();
    }

    private static Optional<String> withinValue(String what, Optional<Money> max, Optional<Money> entered) {
        if (max.isEmpty()) {
            return Optional.empty();
        }
        if (entered.isEmpty()) {
            return Optional.of("the " + what + " was not entered");
        }
        return entered.get().isGreaterThan(max.get())
                ? Optional.of("the " + what + " " + entered.get() + ", above " + max.get())
                : Optional.empty();
    }

    private static boolean applies(NodeContext ctx, RuleId row, RuleVersion version) {
        return ctx.inRegime(row, version).applies();
    }

    private static RuleVersion version(NodeContext ctx, RuleId row) {
        return TemporallyApportionedCap.governingVersion(ctx.rule(row), ctx.inputs().temporal());
    }
}
