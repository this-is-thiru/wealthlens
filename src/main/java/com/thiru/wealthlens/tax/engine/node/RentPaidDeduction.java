package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.input.RentDeclaration;
import com.thiru.wealthlens.tax.engine.input.Tenancy;
import com.thiru.wealthlens.tax.engine.pipeline.ComponentSet;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.RegimeVerdict;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapResult;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.generated.ComponentCodes;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * s.134 — rent paid for one's own residence without HRA — for {@link ChapterEightNode} (S2; S4 r.65; D-141). Claimed
 * by the Form No. 31 declaration on the tenancies' rent; the least of rent over 10% of total income, ₹5000 for each
 * month of stay, and 25% of total income, where total income is before this deduction (s.134(5)) — so it runs last,
 * on what the other deductions leave of gross total income. A nil line names the regime or the first s.134(4) bar.
 */
final class RentPaidDeduction {

    static final Set<RuleSetId> RULES = Set.of(RuleSetIds.RS_DED_RENT_PAID);

    private static final BaseId RENT_PAID = new BaseId("RENT_PAID");
    private static final BaseId TOTAL_INCOME = new BaseId("TOTAL_INCOME");
    private static final BaseId MONTH = new BaseId("MONTH");

    private RentPaidDeduction() {
    }

    /** The line, numbered {@code sequence}, on total income before this deduction; none without a declaration. */
    static Optional<TraceLine> line(NodeContext ctx, Money totalIncomeBefore, int sequence) {
        Optional<RentDeclaration> claimed = ctx.inputs().entered().rentDeclaration();
        if (claimed.isEmpty()) {
            return Optional.empty();
        }
        if (!(ctx.inputs().assessee() instanceof Individual)) {
            throw new IllegalArgumentException("s.134 is claimed for the assessee's own residence; a Hindu undivided"
                    + " family's claim is not built (D-141)");
        }
        RentDeclaration declaration = claimed.get();
        requireWithinYear(ctx);
        requireMonthsOccupied(ctx, declaration);
        Money rent = rented(ctx).stream().map(Tenancy::rentPaid).reduce(Money.ZERO, Money::plus);
        RuleVersion version = TemporallyApportionedCap.governingVersion(ctx.ruleOf(RuleSetIds.RS_DED_RENT_PAID),
                ctx.inputs().temporal());
        Optional<Barred> bar = bar(ctx, version, declaration);
        if (bar.isPresent()) {
            return Optional.of(ctx.traceLine(sequence, ctx.ruleIdOf(RuleSetIds.RS_DED_RENT_PAID), StepKind.DEDUCTION,
                            rent, Money.ZERO)
                    .withLimitedBy(bar.get().text())
                    .withReason(bar.get().reason()));
        }
        CapResult allowed = TemporallyApportionedCap.apply(ctx.ruleOf(RuleSetIds.RS_DED_RENT_PAID), ctx.inputs().temporal(),
                new CapContext(Map.of(RENT_PAID, rent, TOTAL_INCOME, totalIncomeBefore), Map.of(),
                        Map.of(MONTH, declaration.monthsOfStay())));
        return Optional.of(ctx.traceLine(sequence, ctx.ruleIdOf(RuleSetIds.RS_DED_RENT_PAID), StepKind.DEDUCTION,
                        rent, allowed.value())
                .withCapResult(allowed)
                .withLimitedBy(allowed.limitedBy()
                + ", on total income before this deduction " + totalIncomeBefore));
    }

    /** Whether a rent declaration is entered at all. */
    static boolean entered(NodeContext ctx) {
        return ctx.inputs().entered().rentDeclaration().isPresent();
    }

    /** The regime, then s.134(4) in its order: a home owned at the place, an occupied home elsewhere, HRA. */
    private static Optional<Barred> bar(NodeContext ctx, RuleVersion version, RentDeclaration declaration) {
        RegimeVerdict verdict = ctx.inRegime(ctx.ruleIdOf(RuleSetIds.RS_DED_RENT_PAID), version);
        if (!verdict.applies()) {
            return Optional.of(new Barred(verdict.whyNot(), verdict.reason()));
        }
        if (declaration.ownsHomeWhereResidesOrWorks()) {
            return Optional.of(new Barred("a residential accommodation owned at the place of residence or work"
                    + " (s.134(4)(a)(i))", new Reason(ReasonCodes.RENT_OWNS_HOME_HERE, Map.of())));
        }
        if (declaration.ownsOccupiedHomeElsewhere()) {
            return Optional.of(new Barred("an occupied residential accommodation owned elsewhere (s.134(4)(a)(ii))",
                    new Reason(ReasonCodes.RENT_OWNS_HOME_ELSEWHERE, Map.of())));
        }
        boolean receivesHra = ctx.get(NodeIds.INPUTS_COMPONENTS, ComponentSet.class).in(HeadCode.SALARIES).stream()
                .anyMatch(line -> line.code().equals(ComponentCodes.HRA) && line.amount().isGreaterThan(Money.ZERO));
        if (receivesHra) {
            return Optional.of(new Barred("house rent allowance received, income in Schedule III Sl. 11 (s.134(4)(b))",
                    new Reason(ReasonCodes.RENT_RECEIVES_HRA, Map.of())));
        }
        return Optional.empty();
    }

    /** What bars the deduction: the audit text and the same as facts (W-327c1, D-684). */
    private record Barred(String text, Reason reason) {
    }

    /**
     * A tenancy's rent is the rent paid for its whole period, so a period the year does not contain would add another
     * year's rent (W-351c C-19; D-1288) — refused here, not left to the house rent allowance's own check.
     */
    private static void requireWithinYear(NodeContext ctx) {
        TaxYearId year = ctx.inputs().taxYear();
        for (Tenancy tenancy : rented(ctx)) {
            if (!tenancy.occupied().liesWithin(DateRange.between(year.startsOn(), year.endsOn()))) {
                throw new IllegalArgumentException("A tenancy occupied " + tenancy.occupied() + " runs outside the tax"
                        + " year " + year.label() + "; enter the part of it within the year, with the rent paid for"
                        + " that part");
            }
        }
    }

    /**
     * The declared months of stay may not exceed the calendar months the tenancies occupy in the tax year (C2a); each
     * lies within the year, {@link #requireWithinYear}.
     */
    private static void requireMonthsOccupied(NodeContext ctx, RentDeclaration declaration) {
        TaxYearId year = ctx.inputs().taxYear();
        Set<YearMonth> occupied = new HashSet<>();
        for (Tenancy tenancy : rented(ctx)) {
            LocalDate from = tenancy.occupied().from();
            LocalDate to = tenancy.occupied().to().orElse(year.endsOn());
            for (YearMonth month = YearMonth.from(from); !month.isAfter(YearMonth.from(to)); month = month.plusMonths(1)) {
                occupied.add(month);
            }
        }
        if (declaration.monthsOfStay() > occupied.size()) {
            throw new IllegalArgumentException("The rent declaration states " + declaration.monthsOfStay()
                    + " months of stay, but the rented tenancies occupy " + occupied.size() + " calendar months of "
                    + year.label() + " (D-141)");
        }
    }

    /** The tenancies that are rented: a home the assessee owns pays no rent. */
    private static List<Tenancy> rented(NodeContext ctx) {
        return ctx.inputs().entered().tenancies().stream().filter(tenancy -> !tenancy.ownedByAssessee()).toList();
    }
}
