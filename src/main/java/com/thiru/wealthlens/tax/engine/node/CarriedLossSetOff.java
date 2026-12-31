package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.RegimeVerdict;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.LossCarryForward;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Losses carried in from earlier years, set off against this year's income after this year's own set-off — one
 * mechanism for every carried loss (S2 ss.110, 111, 121, 202(3); 1961 ss.71B, 74, 80, 115BAC(3); D-263). A part of
 * {@link SetOffNode}, which states each ledger's losses as {@link CarriedLosses}.
 *
 * <p>The row's {@link LossCarryForward} says what the law says: the head the loss is set off against, the years it
 * lasts, and whether it must have been determined in a return filed in time. The ledger states the facts: each year's
 * loss as portions, taken in turn, each under the row that governs it and asked of the regime (D-165) — where the
 * regime forbids it, deemed given full effect to. Oldest year first. A year outside the span expires; what is left of
 * a year's loss is a MEASURE line, which next year's ledger reads (D-218).
 */
final class CarriedLossSetOff {

    /**
     * One ledger's carried losses, under the row that carries them.
     *
     * @param row the carry-forward row, whose governing version's {@code carry} this is
     * @param carry the head absorbing, the span and the return condition
     * @param texts the words its lines cite
     * @param businesses the businesses whose profit it may be set off against, where the head absorbing is the business head;
     *     empty otherwise (W-622a)
     * @param years the loss of each year of origin, in any order
     */
    record CarriedLosses(RuleId row, LossCarryForward carry, CarriedLossTexts texts, Set<BusinessProfits.Business> businesses,
            List<CarriedLoss> years) {

        CarriedLosses {
            if (businesses.isEmpty() == (carry.absorbedBy() == HeadCode.BUSINESS_OR_PROFESSION)) {
                throw new IllegalArgumentException(row + " is set off against " + carry.absorbedBy()
                        + ", so the businesses it reaches are named for the business head and for no other, but were " + businesses);
            }
            businesses = Set.copyOf(businesses);
            years = List.copyOf(years);
        }
    }

    /**
     * What is left of one year's loss.
     *
     * @param arose the tax year it arose in
     * @param determinedInReturnFiledInTime the ledger's return fact, empty where the ledger states none
     * @param portions its parts, in the order they are used
     */
    record CarriedLoss(TaxYearId arose, Optional<Boolean> determinedInReturnFiledInTime, List<Portion> portions) {

        CarriedLoss {
            portions = List.copyOf(portions);
        }

        Money remaining() {
            return portions.stream().map(Portion::amount).reduce(Money.ZERO, Money::plus);
        }
    }

    /**
     * A part of a year's loss used on its own.
     *
     * @param amount what is left of it
     * @param row the row that governs it, which its lines name and the regime is asked of
     * @param reaches the capital-gains parts it may be set off against, where the head absorbing is capital gains
     * @param setOffText a SET_OFF line's words, given the head or part that absorbed it
     */
    record Portion(Money amount, RuleId row, Predicate<CapitalGainsPart> reaches, Function<String, String> setOffText) {
    }

    /**
     * The words a ledger's lines cite, which differ by section.
     *
     * @param noun what the loss is called in a refusal ("house-property loss")
     * @param expiredCitation the sections a loss expires under
     * @param stillCarriedCitation the sections a loss is still carried under
     * @param notDeterminedInTimeCitation the sections refusing a loss not determined in a return filed in time —
     *     present exactly where the ledger states the return fact
     */
    record CarriedLossTexts(String noun, String expiredCitation, String stillCarriedCitation,
            Optional<String> notDeterminedInTimeCitation) {
    }

    /**
     * What one ledger brought into the year and leaves carried, under the head its row sets it off against
     * (W-090c1b2, D-528).
     *
     * @param broughtForward each carried year's remaining loss the law still carries into the year, before set-off
     * @param left what of it is left, still carried forward, by the year it arose, oldest first
     */
    record LedgerTotals(Money broughtForward, List<YearLeft> left) {

        LedgerTotals {
            left = List.copyOf(left);
        }

        Money stillCarried() {
            return left.stream().map(YearLeft::total).reduce(Money.ZERO, Money::plus);
        }
    }

    /**
     * What is left of one year's loss.
     *
     * @param byPortion what is left of each of its portions, in the order they were stated
     */
    record YearLeft(TaxYearId arose, List<Money> byPortion) {

        YearLeft {
            byPortion = List.copyOf(byPortion);
        }

        Money total() {
            return byPortion.stream().reduce(Money.ZERO, Money::plus);
        }
    }

    private final NodeContext ctx;
    private final Map<HeadCode, Money> income;
    private final CapitalGainsAbsorption parts;
    private final BusinessProfits business;
    private final List<TraceLine> lines;

    private CarriedLossSetOff(NodeContext ctx, Map<HeadCode, Money> income, CapitalGainsAbsorption parts,
            BusinessProfits business, List<TraceLine> lines) {
        this.ctx = ctx;
        this.income = income;
        this.parts = parts;
        this.business = business;
        this.lines = lines;
    }

    /** Sets {@code losses} off, lowering the head's income and, for capital gains, the parts; returns its totals. */
    static LedgerTotals apply(NodeContext ctx, CarriedLosses losses, Map<HeadCode, Money> income,
            CapitalGainsAbsorption parts, BusinessProfits business, List<TraceLine> lines) {
        return new CarriedLossSetOff(ctx, income, parts, business, lines).apply(losses);
    }

    private LedgerTotals apply(CarriedLosses losses) {
        if (losses.carry().requiresReturnFiledInTime() && losses.texts().notDeterminedInTimeCitation().isEmpty()) {
            throw new IllegalArgumentException(losses.row() + " requires a return filed in time, but the "
                    + losses.texts().noun() + " ledger states no such fact to test; the row is a pack defect (D-263)");
        }
        TaxYearId thisYear = ctx.inputs().taxYear();
        List<CarriedLoss> oldestFirst = losses.years().stream()
                .sorted(Comparator.comparingInt(year -> year.arose().startYear())).toList();
        Money broughtForward = Money.ZERO;
        List<YearLeft> left = new ArrayList<>();
        for (CarriedLoss year : oldestFirst) {
            if (year.arose().startYear() >= thisYear.startYear()) {
                throw new IllegalArgumentException("A " + losses.texts().noun() + " carried forward from "
                        + year.arose().label() + " cannot be brought into " + thisYear.label()
                        + "; a loss is carried only to later years");
            }
            if (year.remaining().isGreaterThan(Money.ZERO) && isCarried(losses, year, thisYear)) {
                broughtForward = broughtForward.plus(year.remaining());
                left.add(use(losses, year));
            }
        }
        return new LedgerTotals(broughtForward, left);
    }

    /** Whether the year's loss may be used at all; where not, the line saying why. */
    private boolean isCarried(CarriedLosses losses, CarriedLoss year, TaxYearId thisYear) {
        Money remaining = year.remaining();
        String arose = year.arose().label();
        if (losses.carry().requiresReturnFiledInTime() && !year.determinedInReturnFiledInTime().orElseThrow(
                () -> new IllegalArgumentException("The " + losses.texts().noun() + " of " + arose
                        + " states no return fact, which " + losses.row() + " requires"))) {
            lines.add(ctx.traceLine(lines.size() + 1, losses.row(), StepKind.MEASURE, remaining, Money.ZERO)
                    .withLimitedBy("loss of " + arose + " not carried forward: not determined in a return filed in"
                            + " time (" + losses.texts().notDeterminedInTimeCitation().orElseThrow() + ")")
                    .withReason(new Reason(ReasonCodes.CARRIED_LOSS_NOT_IN_TIME, Map.of("year", new ReasonFact.TaxYearFact(year.arose())))));
            return false;
        }
        if (!losses.carry().span().holds(year.arose(), thisYear)) {
            lines.add(ctx.traceLine(lines.size() + 1, losses.row(), StepKind.MEASURE, remaining, remaining)
                    .withLimitedBy("loss of " + arose + " expired: carried for no more than "
                            + losses.carry().span().succeedingYears() + " tax years after it arose ("
                            + losses.texts().expiredCitation() + ")")
                    .withReason(new Reason(ReasonCodes.CARRIED_LOSS_EXPIRED, Map.of("year", new ReasonFact.TaxYearFact(year.arose()),
                            "years", new ReasonFact.CountFact(losses.carry().span().succeedingYears())))));
            return false;
        }
        return true;
    }

    /** The year's portions in turn; what is left is still carried, and returned. */
    private YearLeft use(CarriedLosses losses, CarriedLoss year) {
        List<Money> byPortion = new ArrayList<>();
        for (Portion portion : year.portions()) {
            byPortion.add(portion.amount().isGreaterThan(Money.ZERO) ? use(losses, year.arose(), portion) : Money.ZERO);
        }
        YearLeft yearLeft = new YearLeft(year.arose(), byPortion);
        Money left = yearLeft.total();
        if (left.isGreaterThan(Money.ZERO)) {
            lines.add(ctx.traceLine(lines.size() + 1, losses.row(), StepKind.MEASURE, year.remaining(), left)
                    .withLimitedBy("loss of " + year.arose().label() + " still carried forward ("
                            + losses.texts().stillCarriedCitation() + ")")
                    .withReason(new Reason(ReasonCodes.CARRIED_LOSS_STILL_CARRIED, Map.of("year", new ReasonFact.TaxYearFact(year.arose())))));
        }
        return yearLeft;
    }

    /** One portion: gone where the regime forbids it, else set off against the head; returns what is left of it. */
    private Money use(CarriedLosses losses, TaxYearId arose, Portion portion) {
        HeadCode absorbedBy = losses.carry().absorbedBy();
        Money amount = portion.amount();
        RegimeVerdict verdict = ctx.inRegime(portion.row(),
                TemporallyApportionedCap.governingVersion(ctx.rule(portion.row()), ctx.inputs().temporal()));
        if (!verdict.applies()) {
            lines.add(ctx.traceLine(lines.size() + 1, portion.row(), StepKind.SET_OFF, amount, Money.ZERO)
                    .withLimitedBy("loss of " + arose.label() + ": " + verdict.whyNot())
                    .withReason(verdict.reason()));
            lines.add(ctx.traceLine(lines.size() + 1, portion.row(), StepKind.MEASURE, amount, amount)
                    .withLimitedBy("loss of " + arose.label() + " deemed to have been given full effect to, and not"
                            + " carried forward (S2 s.202(3); 1961 s.115BAC(3))")
                    .withReason(new Reason(ReasonCodes.LOSS_DEEMED_GIVEN_EFFECT, Map.of("regime", new ReasonFact.RegimeFact(ctx.regime().code())))));
            return Money.ZERO;
        }
        boolean ofBusiness = absorbedBy == HeadCode.BUSINESS_OR_PROFESSION;
        Money available = ofBusiness ? business.of(losses.businesses()) : income.getOrDefault(absorbedBy, Money.ZERO);
        Money taken = absorbedBy == HeadCode.CAPITAL_GAINS
                ? parts.absorb(amount, portion.reaches(), lines, (sequence, part, gain, share) -> ctx.traceLine(
                        sequence, portion.row(), StepKind.SET_OFF, gain, share)
                        .withLimitedBy(portion.setOffText().apply(part.toString()))
                        .withReason(new Reason(ReasonCodes.CARRIED_LOSS_AGAINST_PART, Map.of(
                                "year", new ReasonFact.TaxYearFact(arose), "part", new ReasonFact.PartFact(part)))))
                : Money.min(amount, available);
        if (taken.isGreaterThan(Money.ZERO)) {
            income.merge(absorbedBy, taken, Money::minus);
            if (ofBusiness) {
                business.take(taken, losses.businesses());
            }
            if (absorbedBy != HeadCode.CAPITAL_GAINS) {
                lines.add(ctx.traceLine(lines.size() + 1, portion.row(), StepKind.SET_OFF, available, taken)
                        .withLimitedBy(portion.setOffText().apply(absorbedBy.toString()))
                        .withReason(new Reason(ReasonCodes.CARRIED_LOSS_AGAINST_HEAD, Map.of(
                                "year", new ReasonFact.TaxYearFact(arose), "head", new ReasonFact.HeadFact(absorbedBy)))));
            }
        }
        return amount.minus(taken);
    }
}
