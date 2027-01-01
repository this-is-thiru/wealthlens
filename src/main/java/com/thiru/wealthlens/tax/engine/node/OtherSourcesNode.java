package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.BusinessTrustUnits;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.GiftReceived;
import com.thiru.wealthlens.tax.engine.input.LifePolicyReceipt;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.input.ProvidentFundAccount;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapShape;
import com.thiru.wealthlens.tax.engine.rules.cap.PercentOfBase;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.DerivedOtherSource;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Income from other sources (S2 ss.92–94; 1961 ss.56–58; {@code DR 01} R17; D-194): interest, dividends, Mutual Fund
 * unit income and interest on compensation, each less what the law lets the assessee deduct against it in the year.
 *
 * <p>Interest bears the banker's commission (on securities only) and other expenditure laid out wholly and exclusively
 * for it. Dividends and unit income bear nothing but interest expense, and that only up to twenty per cent of the
 * year's dividend and unit income together ({@link DividendInterestAllowance}) — the proviso caps the year's
 * deduction, not each item's — until TY
 * 2026-27, when nothing at all. A deemed dividend bears nothing in either year; interest on compensation bears half of
 * itself and nothing else. An expense the law does not allow is a nil line naming why, never silently left out.
 *
 * <p>A family pension bears one-third of itself within the regime's limit, and other expenditure; a fund pension's
 * commutation and a Government gratuity received on the employee's death bear the entire amount (D-196).
 *
 * <p>A provident fund's interest on the person's own contributions beyond the threshold is income in full: the
 * interest the fund accrued in the taxable contribution account, as the fund reports it, with the year's excess over
 * the threshold measured per fund to show what entered that account (D-198).
 *
 * <p>Gifts — sums and property received without, or for inadequate, consideration — are income above the threshold:
 * the year's sums together, the year's other property received free together, each immovable property and each
 * other purchase below value on its own; a receipt on an excluded ground counts toward nothing ({@link GiftIncome};
 * D-201).
 *
 * <p>Keyman policy sums, forfeited advances, compensation on termination from someone other than the employer, a
 * business trust's specified sums and the residue are income in full, the first four and the residue bearing other
 * expenditure (D-203). A life policy's sums are excluded or charged by {@link LifePolicySums} (D-205).
 *
 * <p>Each item is its income row's charge, less the share the {@code RS-OS-SHARE} row reaching its kind deducts, less the
 * expenses the expense rows reach — every choice a row's condition on the kind (D-320 – D-323).
 *
 * <p>Which row charges an item is its kind's row in {@code RS-OS-INCOME}; a kind no row charges — winnings, whose rate
 * is deferred in the coverage register, and employee contributions and the letting of machinery, plant or furniture,
 * whose deductions are the business head's (D-202) — is refused (D-321). The head below nil is a loss, which {@link SetOffNode} sets off
 * against the other heads (D-217).
 */
public final class OtherSourcesNode implements ComputationNode {

    /** The item fact a row tests for which kinds of the head's income it reaches: the kind's constant name (D-318). */
    static final ItemFactId KIND = new ItemFactId("othersources.kind");

    private static final BaseId COMMISSION = new BaseId("COMMISSION");
    private static final BaseId EXPENDITURE = new BaseId("EXPENDITURE");
    private static final BaseId BUSINESS_TRUST = new BaseId("BUSINESS_TRUST");

    @Override
    public NodeId produces() {
        return NodeIds.OTHERSOURCES_INCOME;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of();
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(RuleSetIds.RS_OS_MINOR_CHILD_AGE, RuleSetIds.RS_OS_MINOR_CHILD, RuleSetIds.RS_GIFT_GIVER_TAXED, RuleSetIds.RS_OS_BUYBACK,
                RuleSetIds.RS_OS_INCOME, RuleSetIds.RS_OS_TAX_DEDUCTED, RuleSetIds.RS_OS_SHARE, RuleSetIds.RS_OS_DIVIDEND_INTEREST,
                RuleSetIds.RS_OS_BANKER_COMMISSION, RuleSetIds.RS_OS_OTHER_EXPENDITURE,
                RuleSetIds.RS_OS_PF_TAXABLE_INTEREST, RuleSetIds.RS_OS_GIFT, RuleSetIds.RS_OS_GIFT_IMMOVABLE,
                RuleSetIds.RS_OS_GIFT_PROPERTY_FREE, RuleSetIds.RS_OS_GIFT_PROPERTY_BOUGHT,
                RuleSetIds.RS_OS_GIFT_COVID_DEATH, RuleSetIds.RS_OS_GIFT_EXCLUSION, RuleSetIds.RS_OS_BUSINESS_TRUST,
                RuleSetIds.RS_OS_LIFE_POLICY_RATIO, RuleSetIds.RS_OS_LIFE_POLICY_PREMIUM, RuleSetIds.RS_OS_LIFE_POLICY);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        List<OtherSourcesHead.DerivedReceipt> derived = derivedReceipts(ctx);
        List<OtherSourceItem> entered = TaxDeductedIncome.items(ctx);
        List<OtherSourceItem> items = new ArrayList<>(entered);
        derived.forEach(receipt -> items.add(receipt.item()));
        List<ProvidentFundAccount> accounts = ctx.inputs().entered().providentFundAccounts();
        List<GiftReceived> gifts = ctx.inputs().entered().giftsReceived();
        List<BusinessTrustUnits> trusts = ctx.inputs().entered().businessTrustUnits();
        List<LifePolicyReceipt> policies = ctx.inputs().entered().lifePolicyReceipts();
        if (items.isEmpty() && accounts.isEmpty() && gifts.isEmpty() && trusts.isEmpty() && policies.isEmpty()) {
            return NodeResult.untraced(new OtherSourcesHead(Money.ZERO, Map.of()));
        }
        requireCharged(ctx, items);
        OtherSourcesLines lines = new OtherSourcesLines(ctx, ctx.inputs().temporal());
        for (OtherSourcesHead.DerivedReceipt receipt : derived) {
            CapitalGainsInput.Bucket bucket = ctx.inputs().capitalGains().buckets().get(receipt.sourceBucket());
            RuleRow row = ctx.optionalRuleOf(RuleSetIds.RS_OS_BUYBACK, DisposalActionFacts.of(bucket)).orElseThrow();
            lines.add(row.id(), StepKind.MEASURE, bucket.consideration(), receipt.item().received(),
                    "disposal " + receipt.sourceBucket() + ": receipt classified as " + receipt.item().kind(),
                    new Reason(ReasonCodes.OS_FOR_THIS_ITEM, Map.of()));
        }
        addTaxDeducted(lines);
        Map<String, Money> grossByKind = new HashMap<>();
        MinorChildIncome children = new MinorChildIncome(lines);
        Money head = incomeFromItems(lines, items, grossByKind, children);
        for (int position = 0; position < accounts.size(); position++) {
            Money interest = providentFundInterest(lines, position, accounts.get(position));
            grossByKind.merge(OtherSourcesHead.PROVIDENT_FUND_INTEREST, interest, Money::plus);
            head = head.plus(interest);
        }
        if (!gifts.isEmpty()) {
            Money chargeable = GiftIncome.income(ctx, lines, gifts);
            grossByKind.put(OtherSourcesHead.GIFTS, chargeable);
            head = head.plus(chargeable);
        }
        for (int position = 0; position < trusts.size(); position++) {
            Money sum = businessTrustIncome(lines, position, trusts.get(position));
            grossByKind.merge(OtherSourcesHead.BUSINESS_TRUST, sum, Money::plus);
            head = head.plus(sum);
        }
        if (!policies.isEmpty()) {
            Money sums = LifePolicySums.income(ctx, lines, policies, ctx.inputs().entered().claimedLifePolicies());
            grossByKind.put(OtherSourcesHead.LIFE_POLICY, sums);
            head = head.plus(sums);
        }
        return new NodeResult(new OtherSourcesHead(head, grossByKind, derived, items.subList(0, entered.size()), children.included()),
                lines.all(), enteredBesideBuyback(ctx, derived));
    }

    private static Money incomeFromItems(OtherSourcesLines lines, List<OtherSourceItem> items, Map<String, Money> grossByKind, MinorChildIncome children) {
        Money head = Money.ZERO;
        for (int position = 0; position < items.size(); position++) {
            // An item: its income line, the share its kind's row deducts, then the expenses the expense rows reach;
            // dividends' interest expense is the year's, below. Every choice is a row's, by the item's kind (D-320 – D-323)
            OtherSourceItem item = items.get(position);
            String where = children.source(position);
            Money gross = incomeLine(lines, where, item);
            grossByKind.merge(item.kind().name(), gross, Money::plus);
            Money net = gross.minus(share(lines, where, item)).minus(otherExpenditure(lines, where, item));
            children.include(position, net);
            head = head.plus(net);
        }
        return head.minus(DividendInterestAllowance.allowed(lines, items)).minus(children.exemption(items, grossByKind));
    }

    /** A line for each item tax was deducted from: how much of that tax its income below includes (W-089d). */
    private static void addTaxDeducted(OtherSourcesLines lines) {
        List<OtherSourceItem> asEntered = TaxDeductedIncome.asEntered(lines.ctx());
        for (int position = 0; position < asEntered.size(); position++) {
            OtherSourceItem item = asEntered.get(position);
            if (item.taxDeducted().isGreaterThan(Money.ZERO)) {
                Money included = TaxDeductedIncome.included(lines.ctx(), item);
                lines.add(lines.row(RuleSetIds.RS_OS_TAX_DEDUCTED), StepKind.MEASURE, item.taxDeducted(), included,
                        "item " + position + ": tax deducted counted as received, with " + item.received() + " paid out",
                        new Reason(ReasonCodes.OS_TAX_DEDUCTED_INCLUDED, Map.of("deducted", new ReasonFact.MoneyFact(included),
                                "received", new ReasonFact.MoneyFact(item.received()))));
            }
        }
    }

    /**
     * A notice where dividends were entered in a year a buyback also gives one: the entry may already hold the buyback's,
     * and equal amounts prove nothing, so both stay and the person is told (W-577). It could only lower the tax.
     */
    private static List<TraceAnnotation> enteredBesideBuyback(NodeContext ctx, List<OtherSourcesHead.DerivedReceipt> derived) {
        Money entered = TaxDeductedIncome.asEntered(ctx).stream()
                .filter(item -> item.kind() == OtherSourceKind.DIVIDEND || item.kind() == OtherSourceKind.DEEMED_DIVIDEND)
                .map(OtherSourceItem::received).reduce(Money.ZERO, Money::plus);
        if (derived.isEmpty() || entered.equals(Money.ZERO)) {
            return List.of();
        }
        Money fromBuyback = derived.stream().map(receipt -> receipt.item().received()).reduce(Money.ZERO, Money::plus);
        CapitalGainsInput.Bucket first = ctx.inputs().capitalGains().buckets().get(derived.getFirst().sourceBucket());
        RuleId rule = ctx.optionalRuleOf(RuleSetIds.RS_OS_BUYBACK, DisposalActionFacts.of(first)).orElseThrow().id();
        // The buyback lines are the head's first
        return List.of(TraceAnnotation.of(1, Notice.about(Severity.ATTENTION, "Dividend income of " + entered.inIndianNotation()
                + " was entered, and " + fromBuyback.inIndianNotation() + " from a buyback in the portfolio is also taxed as a dividend. If the"
                + " amount entered includes the buyback, it is counted twice: take it out of the entered dividends.", rule)));
    }

    /** The dated income selected by a rule for a disposal, retaining its source bucket. */
    private static List<OtherSourcesHead.DerivedReceipt> derivedReceipts(NodeContext ctx) {
        List<OtherSourcesHead.DerivedReceipt> receipts = new ArrayList<>();
        List<CapitalGainsInput.Bucket> buckets = ctx.inputs().capitalGains().buckets();
        for (int position = 0; position < buckets.size(); position++) {
            if (ctx.incomeProjection().excludedOtherSources().contains(position)) {
                continue;
            }
            CapitalGainsInput.Bucket bucket = buckets.get(position);
            Optional<RuleRow> row = ctx.optionalRuleOf(RuleSetIds.RS_OS_BUYBACK, DisposalActionFacts.of(bucket));
            if (row.isPresent()) {
                DerivedOtherSource definition = RuleDefinitions.require(TemporallyApportionedCap.governingVersion(
                        row.get(), ctx.inputs().temporal()).definition(), DerivedOtherSource.class, row.get().id());
                OtherSourceItem item = new OtherSourceItem(OtherSourceKind.valueOf(definition.kind()),
                        definition.percent().of(bucket.consideration()), Money.ZERO, Money.ZERO, Money.ZERO, false,
                        Optional.of(bucket.facts().transferredOn()), Money.ZERO);
                receipts.add(new OtherSourcesHead.DerivedReceipt(position, item));
            }
        }
        return List.copyOf(receipts);
    }

    /**
     * S2 s.93(1)(d), (f), (g), (h); 1961 s.57(iia), (iv), s.10(10A)(iii), s.10(10)(i): the share of the item's income
     * the row of {@code RS-OS-SHARE} reaching its kind deducts — a percentage of its base, or the family pension's
     * share; nil where no row reaches it (D-196, D-323).
     */
    private static Money share(OtherSourcesLines lines, String where, OtherSourceItem item) {
        Optional<RuleRow> row = lines.ctx().optionalRuleOf(RuleSetIds.RS_OS_SHARE, factsOf(item));
        if (row.isEmpty()) {
            return Money.ZERO;
        }
        RuleId id = row.get().id();
        Money share = lines.version(id).definition().isPresent()
                ? lines.familyPensionShare(id).deduction(item.received())
                : lines.applied(id, baseOf(lines.ctx(), row.get()), item.received());
        lines.add(id, StepKind.DEDUCTION, item.received(), share, where + ": deducted against " + item.kind(), new Reason(ReasonCodes.OS_FOR_THIS_ITEM, Map.of()));
        return share;
    }

    /** The row of {@code RS-OS-INCOME} that charges the item, chosen by its kind (S2 s.92; 1961 s.56; D-321). */
    private static Optional<RuleRow> incomeRow(NodeContext ctx, OtherSourceItem item) {
        return ctx.optionalRuleOf(RuleSetIds.RS_OS_INCOME, factsOf(item));
    }

    private static RuleRow chargingRow(NodeContext ctx, OtherSourceItem item) {
        return incomeRow(ctx, item).orElseThrow(() -> new IllegalStateException(item.kind() + " passed requireCharged"));
    }

    /** The base an income row's cap is a percentage of — the row's, so no kind's base is written here (D-321). */
    private static BaseId baseOf(NodeContext ctx, RuleRow row) {
        Optional<CapShape> cap = TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal()).cap();
        if (cap.isPresent() && cap.get() instanceof PercentOfBase percent) {
            return percent.base();
        }
        throw new IllegalStateException("Income row " + row.id() + " is not a percentage of a base");
    }

    /** The item's income line on its income row. */
    private static Money incomeLine(OtherSourcesLines lines, String where, OtherSourceItem item) {
        RuleRow row = chargingRow(lines.ctx(), item);
        Money income = lines.applied(row.id(), baseOf(lines.ctx(), row), item.received());
        lines.add(row.id(), StepKind.INCOME, item.received(), income, where + ": " + item.kind(), new Reason(ReasonCodes.OS_FOR_THIS_ITEM, Map.of()));
        return income;
    }

    /** The facts a row's conditions read about one item. */
    static ItemFacts factsOf(OtherSourceItem item) {
        return ItemFacts.of(KIND, item.kind().name());
    }

    /**
     * Whether the row reaches the item: its conditions about the item hold for this one, its others being the
     * person's (W-153a, W-153b; D-319, D-320).
     */
    static boolean reaches(NodeContext ctx, RuleId row, OtherSourceItem item) {
        return RowReach.holdsFor(ctx, ctx.rule(row), factsOf(item));
    }

    /**
     * An interest item's income as the head includes it — the interest less the banker's commission and the
     * expenditure, each where its row reaches the item, nothing where payable outside India untaxed — the figure s.153
     * is worked on (D-228, D-231). {@link #itemIncome} traces the same arithmetic.
     */
    static Money interestIncluded(NodeContext ctx, OtherSourceItem item) {
        TemporalContext t = ctx.inputs().temporal();
        RuleRow incomeRow = chargingRow(ctx, item);
        Money income = applied(ctx, t, incomeRow.id(), baseOf(ctx, incomeRow), item.received());
        boolean allowed = !item.payableOutsideIndiaUntaxed();
        RuleId commissionRow = ctx.ruleIdOf(RuleSetIds.RS_OS_BANKER_COMMISSION);
        Money commission = allowed && reaches(ctx, commissionRow, item) && item.bankerCommission().isGreaterThan(Money.ZERO)
                ? applied(ctx, t, commissionRow, COMMISSION, item.bankerCommission()) : Money.ZERO;
        RuleId expenditureRow = ctx.ruleIdOf(RuleSetIds.RS_OS_OTHER_EXPENDITURE);
        Money expenses = expenditureClaimed(ctx, item);
        Money expenditure = allowed && reaches(ctx, expenditureRow, item) && expenses.isGreaterThan(Money.ZERO)
                ? applied(ctx, t, expenditureRow, EXPENDITURE, expenses) : Money.ZERO;
        return income.minus(commission).minus(expenditure);
    }

    /** The item's other expenditure, and its interest expense where the year's dividend limit does not take it. */
    private static Money expenditureClaimed(NodeContext ctx, OtherSourceItem item) {
        boolean interestToTheLimit = reaches(ctx, ctx.ruleIdOf(RuleSetIds.RS_OS_DIVIDEND_INTEREST), item);
        return interestToTheLimit ? item.otherExpenditure() : item.interestExpense().plus(item.otherExpenditure());
    }

    private static Money applied(NodeContext ctx, TemporalContext t, RuleId rule, BaseId base, Money amount) {
        return TemporallyApportionedCap.apply(ctx.rule(rule), t, CapContext.of(base, amount)).value();
    }

    /**
     * S2 s.93(1)(a), (e); 1961 s.57(i), (iii): a banker's commission, and the interest expense and other expenditure
     * laid out for the income, each deducted where its row reaches the item and a nil line naming the kind where not.
     */
    private static Money otherExpenditure(OtherSourcesLines lines, String where, OtherSourceItem item) {
        Money deducted = Money.ZERO;
        if (item.bankerCommission().isGreaterThan(Money.ZERO)) {
            RuleId row = lines.row(RuleSetIds.RS_OS_BANKER_COMMISSION);
            deducted = reaches(lines.ctx(), row, item)
                    ? lines.deduction(row, COMMISSION, item, item.bankerCommission(), where)
                    : lines.nil(row, item.bankerCommission(), where + ": a banker's commission is not deducted against "
                            + item.kind(), new Reason(ReasonCodes.OS_EXPENSE_NOT_DEDUCTED, Map.of()));
        }
        Money expenses = expenditureClaimed(lines.ctx(), item);
        if (expenses.isGreaterThan(Money.ZERO)) {
            RuleId row = lines.row(RuleSetIds.RS_OS_OTHER_EXPENDITURE);
            deducted = deducted.plus(reaches(lines.ctx(), row, item)
                    ? lines.deduction(row, EXPENDITURE, item, expenses, where)
                    : lines.nil(row, expenses, where + ": expenditure is not deducted against " + item.kind(),
                            new Reason(ReasonCodes.OS_EXPENSE_NOT_DEDUCTED, Map.of())));
        }
        return deducted;
    }

    /** S2 s.92(2)(k); 1961 s.56(2)(xii): the holding's specified sum, A − B − C, nil where B and C exceed A. */
    private static Money businessTrustIncome(OtherSourcesLines lines, int position, BusinessTrustUnits units) {
        Money income = lines.applied(lines.row(RuleSetIds.RS_OS_BUSINESS_TRUST), BUSINESS_TRUST, units.specifiedSum());
        lines.add(lines.row(RuleSetIds.RS_OS_BUSINESS_TRUST), StepKind.INCOME, units.distributed(), income, "business trust holding "
                + position + ": " + units.distributed() + " distributed less " + units.issuedAt() + " issued and "
                + units.chargedEarlier() + " charged earlier, never below nil",
                new Reason(ReasonCodes.BUSINESS_TRUST_SPECIFIED_SUM, Map.of("distributed", new ReasonFact.MoneyFact(units.distributed()), "issued", new ReasonFact.MoneyFact(units.issuedAt()), "earlier", new ReasonFact.MoneyFact(units.chargedEarlier()))));
        return income;
    }

    /**
     * S2 Schedule II Sl. 3(a), 4(a) with S4 r.277; 1961 s.10(11), (12) provisos with Rules 1962 r.9D: the interest
     * accrued in the fund's taxable contribution account, all of it income, and this year's contribution beyond the
     * threshold, which is what entered that account this year.
     */
    private static Money providentFundInterest(OtherSourcesLines lines, int position, ProvidentFundAccount account) {
        String where = "provident fund " + position;
        Money excess = lines.providentFundThreshold().excess(account.contributed(), account.employerContributes());
        lines.add(lines.row(RuleSetIds.RS_OS_PF_TAXABLE_INTEREST), StepKind.MEASURE, account.contributed(), excess,
                where + ": the contribution beyond the threshold enters the taxable contribution account",
                new Reason(ReasonCodes.PF_CONTRIBUTION_ABOVE_THRESHOLD, Map.of()));
        lines.add(lines.row(RuleSetIds.RS_OS_PF_TAXABLE_INTEREST), StepKind.INCOME, account.taxableAccountInterest(),
                account.taxableAccountInterest(), where + ": interest accrued in the taxable contribution account",
                new Reason(ReasonCodes.PF_TAXABLE_ACCOUNT_INTEREST, Map.of()));
        return account.taxableAccountInterest();
    }

    /**
     * Every item a row of {@code RS-OS-INCOME} charges; a kind none charges in the year — today winnings and the
     * business head's kinds (D-202) — is refused by name rather than computed as something else (D-321).
     */
    private static void requireCharged(NodeContext ctx, List<OtherSourceItem> items) {
        for (int position = 0; position < items.size(); position++) {
            OtherSourceItem item = items.get(position);
            if (incomeRow(ctx, item).isEmpty()) {
                throw new IllegalArgumentException("Item " + position + ": no row of " + RuleSetIds.RS_OS_INCOME
                        + " charges " + item.kind() + " in TY " + ctx.inputs().taxYear().label()
                        + ", so it is not computed");
            }
        }
    }
}
