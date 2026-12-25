package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.ProvidentFundPayout;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.PayoutDeduction;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A recognised provident fund's balance paid when employment ended (2025 Schedule XI Part A paras 8 – 10; 1961 Fourth
 * Schedule Part A rr.8 – 10; W-460, D-1555). What an {@code RS-RET-PF-BALANCE} row reaches is excluded from income, and its
 * line says so. What none reaches is taxed by working out again the tax of every year of membership (para 9; 1961 r.9),
 * which this year's inputs cannot give, so the year is refused, naming what the fund should have deducted: a bill
 * without that tax would be short, and one crediting the deduction shorter still.
 */
final class ProvidentFundPayouts {

    private static final BaseId BALANCE = new BaseId("ACCUMULATED_BALANCE");

    private static final ItemFactId FUND = new ItemFactId("pfpayout.fund");
    private static final ItemFactId SERVICE_YEARS = new ItemFactId("pfpayout.service.years");
    private static final ItemFactId SERVICE_ENDED_BY = new ItemFactId("pfpayout.service.ended.by");
    private static final ItemFactId DESTINATION = new ItemFactId("pfpayout.destination");
    private static final ItemFactId ENTIRE_BALANCE = new ItemFactId("pfpayout.entire.balance");

    /** Where a part of the balance went. */
    private enum Destination {
        PERSON,
        RECOGNISED_FUND,
        PENSION_SCHEME
    }

    private ProvidentFundPayouts() {
    }

    /**
     * One line for each part of a balance that is excluded.
     *
     * @throws IllegalArgumentException where a part is not excluded
     */
    static List<TraceLine> excluded(NodeContext ctx, List<ProvidentFundPayout> payouts) {
        List<TraceLine> lines = new ArrayList<>();
        Money taxable = Money.ZERO;
        Money deductedFrom = Money.ZERO;
        for (ProvidentFundPayout payout : payouts) {
            for (Destination destination : Destination.values()) {
                Money part = part(payout, destination);
                if (!part.isGreaterThan(Money.ZERO)) {
                    continue;
                }
                ItemFacts facts = factsOf(payout, destination);
                Optional<RuleRow> row = ctx.optionalRuleOf(RuleSetIds.RS_RET_PF_BALANCE, facts);
                if (row.isPresent()) {
                    Money out = TemporallyApportionedCap.apply(row.get(), ctx.inputs().temporal(), CapContext.of(BALANCE, part)).value();
                    lines.add(ctx.traceLine(lines.size() + 1, row.get().id(), StepKind.EXEMPTION, part, out)
                            .withReason(reason(payout, destination)));
                    continue;
                }
                taxable = taxable.plus(part);
                deductedFrom = ctx.optionalRuleOf(RuleSetIds.RS_RET_PF_DEDUCTION, facts).isPresent() ? deductedFrom.plus(part)
                        : deductedFrom;
            }
        }
        if (taxable.isGreaterThan(Money.ZERO)) {
            throw refused(ctx, payouts, taxable, deductedFrom);
        }
        return lines;
    }

    private static Reason reason(ProvidentFundPayout payout, Destination destination) {
        return destination == Destination.PERSON && payout.taxDeducted().isGreaterThan(Money.ZERO)
                ? new Reason(ReasonCodes.PF_BALANCE_EXCLUDED_TAX_DEDUCTED,
                        Map.of("deducted", new ReasonFact.MoneyFact(payout.taxDeducted())))
                : new Reason(ReasonCodes.PF_BALANCE_EXCLUDED, Map.of());
    }

    private static IllegalArgumentException refused(NodeContext ctx, List<ProvidentFundPayout> payouts, Money taxable,
            Money deductedFrom) {
        Money deducted = payouts.stream().map(ProvidentFundPayout::taxDeducted).reduce(Money.ZERO, Money::plus);
        String expected = deductedFrom.isGreaterThan(Money.ZERO)
                ? " The EPF should deduct " + expectedDeduction(ctx, deductedFrom) + " from it; you entered " + deducted + "."
                : "";
        return new IllegalArgumentException("Your provident fund payout of " + taxable + " is taxable, and the tax on it is"
                + " worked out again for every year you were in the fund, which needs those years' figures (W-623). A tax"
                + " figure without it would be short, so none is given." + expected);
    }

    private static Money expectedDeduction(NodeContext ctx, Money aggregate) {
        ItemFacts scheme = new ItemFacts(Map.of(FUND, ProvidentFundPayout.Fund.EPF_SCHEME.name()), Map.of(), Map.of());
        RuleRow row = ctx.optionalRuleOf(RuleSetIds.RS_RET_PF_DEDUCTION, scheme).orElseThrow();
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal()).definition(),
                PayoutDeduction.class, row.id()).on(aggregate);
    }

    private static Money part(ProvidentFundPayout payout, Destination destination) {
        return switch (destination) {
            case PERSON -> payout.paid();
            case RECOGNISED_FUND -> payout.movedToRecognisedFund();
            case PENSION_SCHEME -> payout.movedToPensionScheme();
        };
    }

    private static ItemFacts factsOf(ProvidentFundPayout payout, Destination destination) {
        Money balance = payout.paid().plus(payout.movedToRecognisedFund()).plus(payout.movedToPensionScheme());
        boolean entire = !balance.isGreaterThan(part(payout, destination));
        return new ItemFacts(Map.of(FUND, payout.fund().name(), SERVICE_ENDED_BY, payout.endedBy().name(),
                DESTINATION, destination.name(), ENTIRE_BALANCE, Boolean.toString(entire)),
                Map.of(SERVICE_YEARS, (long) payout.serviceYears()), Map.of());
    }
}
