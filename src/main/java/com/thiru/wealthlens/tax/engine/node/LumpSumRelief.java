package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.RegimeVerdict;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.EarlierYearsAverage;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.AverageRate;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * The relief on a gratuity, a compensation on termination or a commuted pension received in one sum (2025 s.157(1);
 * Rules 2026 r.73(1) Table Sl. 2 – 5; Form No. 39 rows 4 – 7; W-089a1, D-1202; TY 2025-26: 1961 s.89, Rules 1962
 * r.21A(3) – (5), W-089a2, D-1203): the receipt times the amount by which
 * this year's average rate exceeds the mean of the earlier years' — each earlier year's total income increased by its share
 * of the receipt.
 *
 * <p>Which Table row takes a receipt is {@code RS-REL-ARREARS-RECEIPT}'s, chosen on the receipt's facts; how many earlier
 * years, and what share of the receipt each takes, are the row's {@link EarlierYearsAverage}. A receipt no row takes — a
 * gratuity for under five years' service — is left to the Board under r.73(2) (r.21A(6)) and given nothing here. A row of
 * {@code RS-REL-ARREARS-BAR} the receipt meets refuses it: s.157(2) (1961 s.89 proviso) allows no relief on it at all.
 */
final class LumpSumRelief {

    private static final ItemFactId NATURE = new ItemFactId("receipt.nature");

    private static final ItemFactId SERVICE_YEARS = new ItemFactId("receipt.service.years");

    private static final ItemFactId UNEXPIRED_TERM_YEARS = new ItemFactId("receipt.unexpired.term.years");

    private static final ItemFactId VOLUNTARY_RETIREMENT_DEDUCTION_CLAIMED =
            new ItemFactId("receipt.voluntary.retirement.deduction.claimed");

    private LumpSumRelief() {}

    /**
     * One line for each receipt a row takes, its relief as the line's output.
     *
     * @param taxPayable this year's tax on its total income, the receipt included: R1's numerator
     * @param firstSequence the sequence number of the first line
     * @throws IllegalArgumentException where the year's pack holds no row for such receipts, a bar row refuses one, or one's
     *     earlier years are not those its row averages
     */
    static List<TraceLine> relieve(NodeContext ctx, List<LumpSumReceipt> receipts, Money taxPayable, int firstSequence) {
        if (receipts.isEmpty()) {
            return List.of();
        }
        if (ctx.pack().ruleSet(RuleSetIds.RS_REL_ARREARS_RECEIPT).members().isEmpty()) {
            throw new IllegalArgumentException("Relief for a gratuity, compensation or commuted pension received in one"
                    + " sum is not computed for " + ctx.inputs().taxYear().label() + "; remove the receipts, or enter the"
                    + " relief in the return yourself");
        }
        AverageRate thisYear = AverageRate.of(taxPayable, ctx.get(NodeIds.ROUND_TOTALINCOME, MoneyValue.class).amount());
        List<TraceLine> lines = new ArrayList<>();
        for (LumpSumReceipt receipt : receipts) {
            ItemFacts facts = factsOf(receipt);
            ctx.optionalRuleOf(RuleSetIds.RS_REL_ARREARS_BAR, facts).ifPresent(bar -> {
                throw new IllegalArgumentException("No relief is allowed on a " + receipt.nature() + " of " + receipt.amount()
                        + " on which a voluntary-retirement exemption or deduction was claimed (" + bar.id() + "; 2025 "
                        + governing(ctx, bar).provision2025().reference() + "; 1961 "
                        + governing(ctx, bar).provision1961().reference() + ")");
            });
            ctx.optionalRuleOf(RuleSetIds.RS_REL_ARREARS_RECEIPT, facts).ifPresent(row -> lines.add(
                    relieved(ctx, row, receipt, thisYear, firstSequence + lines.size())));
        }
        return lines;
    }

    private static TraceLine relieved(NodeContext ctx, RuleRow row, LumpSumReceipt receipt, AverageRate thisYear,
            int sequence) {
        RuleVersion version = governing(ctx, row);
        EarlierYearsAverage spread = RuleDefinitions.require(version.definition(), EarlierYearsAverage.class, row.id());
        requireEarlierYears(ctx, row, receipt, spread);
        RegimeVerdict verdict = ctx.inRegime(row.id(), version);
        if (!verdict.applies()) {
            return TraceLine.of(sequence, NodeIds.TAX_RELIEF_ARREARS, row.id(), StepKind.RELIEF,
                            MoneyValue.of(receipt.amount()), MoneyValue.of(Money.ZERO), version.provenance())
                    .withRegimeVerdict(verdict);
        }
        Money share = receipt.amount().scaledBy(1, spread.shareOneOver());
        AverageRate earlier = AverageRate.mean(receipt.earlierYears().stream()
                .map(year -> AverageRate.of(year.taxOnEnhancedTotalIncome(), year.totalIncome().plus(share)))
                .toList());
        Money relief = thisYear.excessOver(earlier, receipt.amount());
        return TraceLine.of(sequence, NodeIds.TAX_RELIEF_ARREARS, row.id(), StepKind.RELIEF, MoneyValue.of(receipt.amount()),
                MoneyValue.of(relief), version.provenance());
    }

    /** Y2 to Y(n+1): exactly the years immediately preceding the year of receipt that the row averages. */
    private static void requireEarlierYears(NodeContext ctx, RuleRow row, LumpSumReceipt receipt,
            EarlierYearsAverage spread) {
        int received = ctx.inputs().taxYear().startYear();
        List<TaxYearId> expected = IntStream.rangeClosed(1, spread.years()).mapToObj(back -> TaxYearId.of(received - back))
                .toList();
        List<TaxYearId> entered = receipt.earlierYears().stream().map(LumpSumReceipt.EarlierYear::year)
                .sorted((left, right) -> Integer.compare(right.startYear(), left.startYear())).toList();
        if (!entered.equals(expected)) {
            throw new IllegalArgumentException(row.id() + " averages the " + spread.years() + " tax years immediately"
                    + " preceding " + ctx.inputs().taxYear().label() + ", " + expected.stream().map(TaxYearId::label)
                    .toList() + ", but the " + receipt.nature() + " of " + receipt.amount() + " lists "
                    + entered.stream().map(TaxYearId::label).toList());
        }
    }

    private static RuleVersion governing(NodeContext ctx, RuleRow row) {
        return TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal());
    }

    private static ItemFacts factsOf(LumpSumReceipt receipt) {
        Map<ItemFactId, Long> quantities = new HashMap<>();
        receipt.serviceYears().ifPresent(years -> quantities.put(SERVICE_YEARS, years.longValue()));
        receipt.unexpiredTermYears().ifPresent(years -> quantities.put(UNEXPIRED_TERM_YEARS, years.longValue()));
        return new ItemFacts(Map.of(NATURE, receipt.nature().name(), VOLUNTARY_RETIREMENT_DEDUCTION_CLAIMED,
                Boolean.toString(receipt.voluntaryRetirementDeductionClaimed())), quantities, Map.of());
    }
}
