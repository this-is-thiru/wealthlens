package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.HouseProperty;
import com.thiru.wealthlens.tax.engine.input.HousingLoan;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.OwnResidenceInterestLimit;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.definition.TaxYearSpan;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Interest on capital borrowed for a house, for {@link HousePropertyNode} (S2 s.22(1)(b), (c), (2)–(6) with FA 2026
 * s.38; 1961 s.24(b), s.25; {@code DR 01} R16; {@code DR 06} G1.4; D-156). A line per loan and kind of interest: the
 * year's interest and the pre-construction instalment, less what s.130 or s.131 took, nil where payable abroad
 * untaxed. A house other than an own residence deducts it whole; an own residence's interest, gathered across the
 * houses, is limited once — the houses failing the test to one figure, those passing to another, all to the
 * aggregate — and in the new tax regime only what its rows allow there is left to limit.
 */
final class HousePropertyInterest {

    static final Set<RuleSetId> RULES = Set.of(RuleSetIds.RS_HP_INTEREST, RuleSetIds.RS_HP_PRE_CONSTRUCTION,
            RuleSetIds.RS_HP_OWN_RESIDENCE_INTEREST, RuleSetIds.RS_HP_OWN_RESIDENCE_PRE_CONSTRUCTION,
            RuleSetIds.RS_HP_OWN_RESIDENCE_INTEREST_CAP, RuleSetIds.RS_HP_OWN_RESIDENCE_HIGHER_LIMIT);

    /** The year's-interest rows: one reaches the house, by its occupancy (W-157, D-355). */
    private static final List<RuleSetId> YEARS_INTEREST = List.of(RuleSetIds.RS_HP_INTEREST,
            RuleSetIds.RS_HP_OWN_RESIDENCE_INTEREST);

    /**
     * The pre-construction rows: at most one reaches a loan, by the house's occupancy (W-157, D-355) and what the capital
     * was borrowed for (W-158d, D-360).
     */
    private static final List<RuleSetId> PRE_CONSTRUCTION = List.of(RuleSetIds.RS_HP_PRE_CONSTRUCTION,
            RuleSetIds.RS_HP_OWN_RESIDENCE_PRE_CONSTRUCTION);

    /** The s.130 / s.131 rows, whose bar (s.130(4), s.131(3)) leaves interest out of this head. */
    private static final List<RuleSetId> HOUSE_LOANS = List.of(RuleSetIds.RS_DED_HOUSE_LOAN_EARLIER,
            RuleSetIds.RS_DED_HOUSE_LOAN);

    /**
     * What the capital was borrowed for — the {@code LoanUse} name — which the higher-limit and pre-construction rows
     * read (D-355, D-360).
     */
    private static final ItemFactId USE = new ItemFactId("loan.use");

    /** Whether the lender's certificate is furnished for the loan, which the higher-limit and pre-construction rows read (D-355, D-360). */
    private static final ItemFactId LENDER_CERTIFICATE = new ItemFactId("loan.lender.certificate");

    private static final BaseId INTEREST = new BaseId("INTEREST");

    private final NodeContext ctx;
    private final List<TraceLine> lines;
    private final boolean chapterEightBarApplies;
    private Money ownResidenceConditionsMet = Money.ZERO;
    private Money ownResidenceAnyOtherCase = Money.ZERO;

    /** Collects into {@code lines}, the node's own list, so the sequence numbers run on. */
    HousePropertyInterest(NodeContext ctx, List<TraceLine> lines) {
        this.ctx = ctx;
        this.lines = lines;
        this.chapterEightBarApplies = chapterEightBarApplies(ctx);
    }

    /**
     * S2 s.130(4), s.131(3); 1961 s.80EE(4), s.80EEA(4): interest for which one of them "is allowed" no other provision
     * may allow. The housing loans say how much of their interest went there; it must be what those sections allow for
     * the year (W-516, D-1290). Interest they do not allow, above the limit or on a loan failing their conditions, is
     * not barred and stays under this head. In a run where neither applies (the new regime, or their claim withheld)
     * nothing is allowed, so nothing is barred and the split is not read ({@link #chapterEightBarApplies}).
     */
    static void requireChapterEightShareMatches(NodeContext ctx, List<HouseProperty> properties) {
        List<HousingLoan> loans = properties.stream().flatMap(property -> property.loans().stream()).toList();
        if (loans.isEmpty() || !chapterEightBarApplies(ctx)) {
            return;
        }
        Money leftOut = loans.stream().map(HousingLoan::interestDeductedUnderChapterEight).reduce(Money.ZERO,
                Money::plus);
        Money allowed = LoanInterestDeduction.houseLoanInterestAllowed(ctx);
        if (!leftOut.equals(allowed)) {
            throw new IllegalArgumentException("The housing loans leave out " + leftOut + " of interest as deducted"
                    + " under s.130 or s.131, but those sections allow " + allowed + " for the house loans entered"
                    + " under them; interest they allow may not be deducted again, and interest they do not allow"
                    + " (above the limit, or on a loan failing their conditions) stays under this head (S2 s.130(4),"
                    + " s.131(3); 1961 s.80EE(4), s.80EEA(4); D-1290) — enter the same amount on both sides, "
                    + allowed);
        }
    }

    /** Whether s.130 or s.131 applies in this run: only then is any interest allowed there, and so barred here. */
    private static boolean chapterEightBarApplies(NodeContext ctx) {
        return HOUSE_LOANS.stream().map(ctx::ruleIdOf).anyMatch(row -> ctx.inRegime(row,
                TemporallyApportionedCap.governingVersion(ctx.rule(row), ctx.inputs().temporal())).applies());
    }

    /**
     * A house's interest: what is deducted for it outright (a house other than an own residence), and what it adds to
     * the own residences' aggregate before that is limited (W-093a, D-658) — the share Schedule HP shows it.
     */
    record HouseInterest(Money deducted, Money ownResidenceBeforeLimit) {
    }

    /**
     * A house other than an own residence: its interest, deducted whole. An own residence's is only gathered, for
     * {@link #ownResidenceAllowed}; nothing is deducted for it here.
     */
    HouseInterest interestFor(int position, HouseProperty property) {
        boolean ownResidence = HousePropertyNode.isOwnResidence(ctx, property);
        RuleId current = rowFor(YEARS_INTEREST, property);
        Money deducted = Money.ZERO;
        Money own = Money.ZERO;
        for (int i = 0; i < property.loans().size(); i++) {
            HousingLoan loan = property.loans().get(i);
            Money interest = allowed(position, current, loan, yearsInterest(loan), "the year's interest");
            Money instalment = preConstructionRowFor(position, i + 1, property, loan)
                    .map(prior -> allowed(position, prior, loan, instalment(property, loan, prior),
                            "the pre-construction instalment"))
                    .orElse(Money.ZERO);
            if (ownResidence && qualifiesForHigherLimit(property, loan)) {
                ownResidenceConditionsMet = ownResidenceConditionsMet.plus(interest).plus(instalment);
                own = own.plus(interest).plus(instalment);
            } else if (ownResidence) {
                ownResidenceAnyOtherCase = ownResidenceAnyOtherCase.plus(interest).plus(instalment);
                own = own.plus(interest).plus(instalment);
            } else {
                deducted = deducted.plus(interest).plus(instalment);
            }
        }
        return new HouseInterest(deducted, own);
    }

    /**
     * S2 s.22(2), (5); 1961 s.24(b) provisos: the houses failing the test limited together, then all to the aggregate
     * — sub-limit first, then the ceiling, the order {@code AggregateWithCeiling} records.
     */
    Money ownResidenceAllowed() {
        Money gathered = ownResidenceConditionsMet.plus(ownResidenceAnyOtherCase);
        if (gathered.equals(Money.ZERO)) {
            return Money.ZERO;
        }
        RuleVersion version = version(ctx.ruleIdOf(RuleSetIds.RS_HP_OWN_RESIDENCE_INTEREST_CAP));
        OwnResidenceInterestLimit limit = limit(version);
        Money allowed = Money.min(Money.min(ownResidenceAnyOtherCase, limit.anyOtherCase())
                .plus(Money.min(ownResidenceConditionsMet, limit.conditionsMet())), limit.aggregate());
        lines.add(line(ctx.ruleIdOf(RuleSetIds.RS_HP_OWN_RESIDENCE_INTEREST_CAP), version, gathered, allowed)
                .withLimitedBy("own residences: " + ownResidenceConditionsMet + " within " + limit.conditionsMet()
                        + ", " + ownResidenceAnyOtherCase + " within " + limit.anyOtherCase() + ", together within "
                        + limit.aggregate())
                .withReason(new Reason(ReasonCodes.HP_OWN_RESIDENCE_INTEREST_AGGREGATE, Map.of("aggregate", new ReasonFact.MoneyFact(limit.aggregate())))));
        return allowed;
    }

    /** One kind of interest on one loan, through its row: nil outside the regime, else the row's share of it. */
    private Money allowed(int position, RuleId row, HousingLoan loan, Money amount, String what) {
        if (amount.equals(Money.ZERO)) {
            return Money.ZERO;
        }
        RuleVersion version = version(row);
        String where = "property " + position + ", " + what;
        if (!ctx.inRegime(row, version).applies()) {
            lines.add(line(row, version, amount, Money.ZERO)
                    .withLimitedBy(where + ": " + ctx.inRegime(row, version).whyNot())
                    .withReason(ctx.inRegime(row, version).reason()));
            return Money.ZERO;
        }
        if (loan.payableOutsideIndiaUntaxed()) {
            lines.add(line(row, version, amount, Money.ZERO).withLimitedBy(where + ": payable outside India, untaxed"
                    + " and with no agent in India (S2 s.22(6); 1961 s.25)").withReason(new Reason(ReasonCodes.UNTAXED_ABROAD, Map.of())));
            return Money.ZERO;
        }
        // The instalment rows define a span and limit nothing; the year's-interest rows state the whole as a cap.
        Money allowed = version.cap().isEmpty() ? amount
                : TemporallyApportionedCap.apply(ctx.rule(row), ctx.inputs().temporal(),
                        CapContext.of(INTEREST, amount)).value();
        lines.add(line(row, version, amount, allowed).withLimitedBy(where).withReason(new Reason(ReasonCodes.HP_FOR_THIS_PROPERTY, Map.of())));
        return allowed;
    }

    /** The year's interest, less what s.130 or s.131 deducts in a run where either applies. */
    private Money yearsInterest(HousingLoan loan) {
        return chapterEightBarApplies ? loan.interestPayable().minus(loan.interestDeductedUnderChapterEight())
                : loan.interestPayable();
    }

    /**
     * S2 s.22(1)(c); 1961 s.24(b) Explanation: an equal share of the pre-construction interest in the tax year of
     * acquisition and each of the span after it, nil outside it.
     */
    private Money instalment(HouseProperty property, HousingLoan loan, RuleId row) {
        if (loan.preConstructionInterest().equals(Money.ZERO)) {
            return Money.ZERO;
        }
        TaxYearSpan span = RuleDefinitions.require(version(row).definition(), TaxYearSpan.class, row);
        if (!span.holds(TaxYearId.containing(acquiredOn(property)), ctx.inputs().taxYear())) {
            return Money.ZERO;
        }
        int instalments = span.succeedingYears() + 1;
        return loan.preConstructionInterest().apportioned(1, instalments);
    }

    /**
     * S2 s.22(2)(a); 1961 s.24(b) second and third provisos: borrowed to acquire or construct, on or after the
     * earliest date where the Act sets one, completed within the years after the end of the tax year of borrowing,
     * and the lender's certificate furnished.
     */
    private boolean qualifiesForHigherLimit(HouseProperty property, HousingLoan loan) {
        OwnResidenceInterestLimit limit = limit(version(ctx.ruleIdOf(RuleSetIds.RS_HP_OWN_RESIDENCE_INTEREST_CAP)));
        ItemFacts facts = new ItemFacts(Map.of(USE, loan.use().name(), LENDER_CERTIFICATE,
                Boolean.toString(loan.lenderCertificateHeld())), Map.of(), Map.of());
        if (!RowReach.holdsFor(ctx, ctx.ruleOf(RuleSetIds.RS_HP_OWN_RESIDENCE_HIGHER_LIMIT), facts)) {
            return false;
        }
        if (limit.borrowedOnOrAfter().filter(earliest -> loan.borrowedOn().isBefore(earliest)).isPresent()) {
            return false;
        }
        LocalDate completeBy = TaxYearId.containing(loan.borrowedOn()).endsOn()
                .plusYears(limit.completionYearsAfterBorrowingYear());
        return !acquiredOn(property).isAfter(completeBy);
    }

    /** A house acquired or constructed after the tax year has no income in it; its interest is still prior-period. */
    private LocalDate acquiredOn(HouseProperty property) {
        LocalDate acquired = property.acquiredOrConstructedOn().orElseThrow();
        if (acquired.isAfter(ctx.inputs().taxYear().endsOn())) {
            throw new IllegalArgumentException("A house acquired or constructed on " + acquired + ", after the tax"
                    + " year, has no income from house property in it; its interest is pre-construction interest"
                    + " (S2 s.22(1)(c))");
        }
        return acquired;
    }

    /**
     * The pre-construction row that reaches the loan, by the house's occupancy and the loan's use, if one does. Interest
     * entered on a loan none reaches would be ignored, so it is refused (W-158d); several reaching is a pack defect.
     */
    private Optional<RuleId> preConstructionRowFor(int position, int loanPosition, HouseProperty property,
            HousingLoan loan) {
        ItemFacts house = HousePropertyNode.factsOf(property);
        Map<ItemFactId, String> codes = new HashMap<>(house.codes());
        codes.put(USE, loan.use().name());
        ItemFacts facts = new ItemFacts(codes, house.quantities(), house.dates());
        List<RuleId> reaching = PRE_CONSTRUCTION.stream().map(ctx::ruleIdOf)
                .filter(row -> RowReach.holdsFor(ctx, ctx.rule(row), facts))
                .toList();
        if (reaching.size() > 1) {
            throw new IllegalStateException(property.occupancy() + ", " + loan.use() + " is reached by " + reaching
                    + " of the rows of " + PRE_CONSTRUCTION + "; at most one may take it");
        }
        if (reaching.isEmpty() && loan.preConstructionInterest().isGreaterThan(Money.ZERO)) {
            throw new IllegalArgumentException("Property " + position + ", loan " + loanPosition + ": no row of "
                    + PRE_CONSTRUCTION.stream().map(RuleSetId::toString).collect(Collectors.joining(" or "))
                    + " takes pre-construction interest on capital borrowed for " + loan.use() + " in TY "
                    + ctx.inputs().taxYear().label() + "; it would be ignored, so it is refused");
        }
        return reaching.stream().findFirst();
    }

    /** The row of the pair that reaches the house, by its occupancy; exactly one must. */
    private RuleId rowFor(List<RuleSetId> pair, HouseProperty property) {
        ItemFacts facts = HousePropertyNode.factsOf(property);
        List<RuleId> reaching = pair.stream().map(ctx::ruleIdOf)
                .filter(row -> RowReach.holdsFor(ctx, ctx.rule(row), facts))
                .toList();
        if (reaching.size() != 1) {
            throw new IllegalStateException(property.occupancy() + " is reached by " + reaching + " of the rows of "
                    + pair + "; exactly one must take it");
        }
        return reaching.getFirst();
    }

    private OwnResidenceInterestLimit limit(RuleVersion version) {
        return RuleDefinitions.require(version.definition(), OwnResidenceInterestLimit.class,
                ctx.ruleIdOf(RuleSetIds.RS_HP_OWN_RESIDENCE_INTEREST_CAP));
    }

    private RuleVersion version(RuleId row) {
        return TemporallyApportionedCap.governingVersion(ctx.rule(row), ctx.inputs().temporal());
    }

    private TraceLine line(RuleId row, RuleVersion version, Money in, Money out) {
        return TraceLine.of(lines.size() + 1, NodeIds.HOUSEPROPERTY_INCOME, row, StepKind.DEDUCTION,
                MoneyValue.of(in), MoneyValue.of(out), version.provenance());
    }
}
