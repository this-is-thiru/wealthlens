package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack.DepositUse;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.BucketPart;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeBackPeriods;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * The house-reinvestment exemption of an earlier tax year charged as a long-term capital gain of this one (2025 s.86(6),
 * (7); 1961 s.54F(2), (3); W-088i3, D-1205): another residential house bought or built within its period after the
 * original transfer, or the new house transferred within its period after it was bought or built.
 *
 * <p>Whether a charge-back is served at all is {@code RS-CG-CHARGEBACK}'s, on the person type and the original asset's
 * kind; each event's period, and the date it runs from, are its row's {@link ChargeBackPeriods}, so no legal period or
 * boundary is written here. The amount joins the part the {@code RS-CG-PART} rows choose from the original asset's facts,
 * long-term: the Acts charge it "as long-term capital gains", and 1961 s.54F(2) calls it the capital gain arising from the
 * transfer of the original asset (D-1205 C2a). It is the gain of the year the event falls in, so an entry dated outside
 * this tax year is refused; so is one whose transfer is in this year, where the exemption's bar (s.86(5); s.54F(1)
 * proviso) answers instead. One no row serves is refused rather than left uncharged. A deposit not wholly used
 * when its period ends charges its share of the exemption the same way, as a long-term gain of the original asset's part: the
 * Acts say only that it is charged under the head (s.86(4); s.54F(4) proviso; W-088i2, D-1551).
 */
final class ReinvestmentChargeBack {

    static final RuleSetId CHARGE_BACK = RuleSetIds.RS_CG_CHARGEBACK;

    private static final RuleSetId PARTS = RuleSetIds.RS_CG_PART;

    private static final ItemFactId TERM = new ItemFactId("capitalgains.term");

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private static final ItemFactId STT_ON_ACQUISITION = new ItemFactId("capitalgains.stt.acquisition");

    private static final ItemFactId STT_ON_TRANSFER = new ItemFactId("capitalgains.stt.transfer");

    private static final ItemFactId ACQUISITION = new ItemFactId("capitalgains.acquisition");

    private static final String LONG_TERM = "LONG_TERM";

    private ReinvestmentChargeBack() {
    }

    /**
     * Adds each entered charge-back whose event falls within its period to {@code net} and {@code gaining}, under its
     * part, and writes a line for each, charged or not.
     *
     * @throws IllegalArgumentException where an entry's event is outside this tax year, its transfer is in it, or no row
     *     or period serves it
     */
    static void addTo(NodeContext ctx, Map<CapitalGainsPart, Money> net, Map<CapitalGainsPart, Money> gaining,
            List<TraceLine> lines) {
        for (HouseReinvestmentChargeBack chargeBack : ctx.inputs().entered().houseReinvestmentChargeBacks()) {
            requireThisYear(ctx.pack().taxYear(), chargeBack);
            ItemFacts facts = factsOf(chargeBack);
            RuleRow row = ctx.optionalRuleOf(CHARGE_BACK, facts).orElseThrow(() -> new IllegalArgumentException(
                    "No row of " + CHARGE_BACK + " for " + ctx.pack().taxYear().label() + " serves a charge-back on "
                            + chargeBack.assetKind() + ", so whether it is charged cannot be told: " + chargeBack));
            ChargeBackPeriods periods = RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row,
                    ctx.inputs().temporal()).definition(), ChargeBackPeriods.class, row.id());
            Window window = Window.of(periods, chargeBack, row);
            boolean charged = window.holds(chargeBack.eventOn());
            Money amount = chargeBack.depositUse().map(use -> unusedShare(chargeBack, use, window))
                    .orElse(charged ? chargeBack.notCharged() : Money.ZERO);
            TraceLine line = ctx.traceLine(lines.size() + 1, row.id(), StepKind.INCOME, chargeBack.notCharged(), amount);
            lines.add(chargeBack.depositUse().map(use -> withDepositReason(line, use, window, amount))
                    .orElseGet(() -> line.withLimitedBy(limitOf(chargeBack, window, charged))
                            .withReason(whyOf(chargeBack, window, charged))));
            if (amount.isGreaterThan(Money.ZERO)) {
                CapitalGainsPart part = partOf(ctx, chargeBack, facts);
                net.merge(part, amount, Money::plus);
                gaining.merge(part, amount, Money::plus);
            }
        }
    }

    /**
     * The part of the earlier year's exemption an unused deposit charges: the amount not charged, less what would not have
     * been charged had the money actually used been the new house's cost (s.86(4)(a); s.54F(4) proviso (i)). Money used past
     * the cost that was counted leaves nothing to charge, so the cap on that cost needs no second reading here.
     *
     * @throws IllegalArgumentException where the entry is not dated the day the period ends
     */
    private static Money unusedShare(HouseReinvestmentChargeBack chargeBack, DepositUse use, Window window) {
        if (!chargeBack.eventOn().equals(window.to())) {
            throw new IllegalArgumentException("The period for using a deposit made for the transfer of "
                    + chargeBack.transferDate() + " ends on " + window.to() + ", so what is unused is charged as of that day,"
                    + " not " + chargeBack.eventOn() + ": " + chargeBack);
        }
        Money kept = use.utilised().isLessThan(use.netConsideration())
                ? use.gain().scaledBy(use.utilised(), use.netConsideration()) : use.gain();
        return kept.isLessThan(chargeBack.notCharged()) ? chargeBack.notCharged().minus(kept) : Money.ZERO;
    }

    private static TraceLine withDepositReason(TraceLine line, DepositUse use, Window window, Money amount) {
        boolean charged = amount.isGreaterThan(Money.ZERO);
        return line.withLimitedBy(use.utilised() + " was used on the new house by " + window.to() + ", against the net"
                        + " consideration " + use.netConsideration() + (charged ? ", so the rest of the exemption is charged this"
                                + " year" : ", so the exemption stands") + " (S2 s.86(4); 1961 s.54F(4) proviso)")
                .withReason(new Reason(charged ? ReasonCodes.CG_REINVESTMENT_DEPOSIT_UNUSED
                        : ReasonCodes.CG_REINVESTMENT_DEPOSIT_USED, Map.of(
                                "used", new ReasonFact.MoneyFact(use.utilised()), "to", new ReasonFact.DateFact(window.to()))));
    }

    private static void requireThisYear(TaxYearId year, HouseReinvestmentChargeBack chargeBack) {
        if (!year.contains(chargeBack.eventOn())) {
            throw new IllegalArgumentException("A charge-back is charged in the tax year its event falls in, but "
                    + chargeBack.eventOn() + " is outside " + year.label() + ": " + chargeBack);
        }
        if (year.contains(chargeBack.transferDate())) {
            throw new IllegalArgumentException("A charge-back answers an exemption an earlier tax year allowed, but the"
                    + " transfer of " + chargeBack.transferDate() + " is in " + year.label()
                    + "; this year's other houses are the exemption's bar, entered on the reinvestment: " + chargeBack);
        }
    }

    /** The original asset's facts, long-term, as the rows of both sets test them. */
    private static ItemFacts factsOf(HouseReinvestmentChargeBack chargeBack) {
        return new ItemFacts(Map.of(TERM, LONG_TERM, ASSET, chargeBack.assetKind(),
                STT_ON_ACQUISITION, chargeBack.sttOnAcquisition(), STT_ON_TRANSFER, chargeBack.sttOnTransfer(),
                ACQUISITION, chargeBack.acquisitionMode()), Map.of(), Map.of());
    }

    /**
     * The part the one row of {@code RS-CG-PART} the original asset's facts meet names.
     *
     * @throws IllegalArgumentException if no row covers them
     */
    private static CapitalGainsPart partOf(NodeContext ctx, HouseReinvestmentChargeBack chargeBack, ItemFacts facts) {
        return ctx.optionalRuleOf(PARTS, facts)
                .map(row -> RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row,
                        ctx.inputs().temporal()).definition(), BucketPart.class, row.id()).part())
                .orElseThrow(() -> new IllegalArgumentException("A charge-back of " + chargeBack.notCharged()
                        + " falls in no row of " + PARTS + " for " + ctx.pack().taxYear().label()
                        + ", so no provision is known to charge it: " + chargeBack));
    }

    private static String limitOf(HouseReinvestmentChargeBack chargeBack, Window window, boolean charged) {
        String event = chargeBack.event() + " on " + chargeBack.eventOn();
        return charged
                ? event + " is within " + window.from() + " to " + window.to() + ", so the exemption allowed for the"
                        + " transfer of " + chargeBack.transferDate() + " is charged this year (S2 s.86(6), (7); 1961"
                        + " s.54F(2), (3))"
                : event + " is outside " + window.from() + " to " + window.to() + ", so the exemption allowed for the"
                        + " transfer of " + chargeBack.transferDate() + " stands";
    }

    private static Reason whyOf(HouseReinvestmentChargeBack chargeBack, Window window, boolean charged) {
        return new Reason(charged ? ReasonCodes.CG_REINVESTMENT_CHARGED_BACK
                : ReasonCodes.CG_REINVESTMENT_NOT_CHARGED_BACK, Map.of(
                        "on", new ReasonFact.DateFact(chargeBack.eventOn()),
                        "from", new ReasonFact.DateFact(window.from()), "to", new ReasonFact.DateFact(window.to())));
    }

    /** The days the event may fall on, ends included, counted from the date the row's period names. */
    private record Window(LocalDate from, LocalDate to) {

        static Window of(ChargeBackPeriods periods, HouseReinvestmentChargeBack chargeBack, RuleRow row) {
            ChargeBackPeriods.Period period = periods.periodFor(chargeBack.event().name())
                    .orElseThrow(() -> new IllegalArgumentException(row.id() + " gives no period for "
                            + chargeBack.event() + ", so whether it charges the exemption back cannot be told"));
            LocalDate from = period.from() == ChargeBackPeriods.Anchor.ORIGINAL_TRANSFER
                    ? chargeBack.transferDate() : chargeBack.newAssetOn().orElseThrow();
            return new Window(from, from.plusMonths(period.months()));
        }

        boolean holds(LocalDate day) {
            return !day.isBefore(from) && !day.isAfter(to);
        }
    }
}
