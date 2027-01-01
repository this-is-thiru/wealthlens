package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.definition.GiverTaxedGifts;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/** Keep the recipient attached to each income line and pool a child's net receipts before applying the exemption. */
@RequiredArgsConstructor
final class MinorChildIncome {
    private final OtherSourcesLines lines;
    private final Map<Integer, Money> included = new LinkedHashMap<>();
    private final Map<String, List<Integer>> positionsByChild = new LinkedHashMap<>();

    private Optional<IncomeOfAnother> entry(int position) {
        EnteredFacts facts = lines.ctx().inputs().entered();
        int index = position - facts.otherSourceItems().size();
        return index < 0 || index >= facts.incomeOfOthers().size()
                ? Optional.empty() : Optional.of(facts.incomeOfOthers().get(index));
    }

    String source(int position) {
        return "item " + position + entry(position).map(this::recipient).orElse("");
    }

    private String recipient(IncomeOfAnother entry) {
        if (entry.childMemberId().isPresent()) {
            String id = entry.childMemberId().orElseThrow();
            FamilySnapshot.Member child = lines.ctx().inputs().family().member(id)
                    .filter(member -> member.relationship() == FamilySnapshot.Relationship.CHILD)
                    .orElseThrow(() -> new IllegalArgumentException("Select a child from this taxpayer's family."));
            if (child.disability().isPresent()) {
                throw new IllegalArgumentException("Leave out the income of a child with a recorded disability.");
            }
            ChildIncomePeriod.of(lines.ctx().ruleOf(RuleSetIds.RS_OS_MINOR_CHILD_AGE), lines.ctx().inputs().temporal(),
                    child.dateOfBirth()).requireMinor(entry.item().receivedOn());
            return " received by minor child " + id;
        }
        RuleId rule = lines.row(RuleSetIds.RS_GIFT_GIVER_TAXED);
        GiverTaxedGifts gifts = RuleDefinitions.require(lines.version(rule).definition(), GiverTaxedGifts.class, rule);
        if (!gifts.isGiversIncome(entry.relation().name(), entry.givenOn().orElseThrow())) {
            throw new IllegalArgumentException("Income from a gift to this relative on that date does not count as yours.");
        }
        return " received by " + entry.relation() + " from money given on " + entry.givenOn().orElseThrow();
    }

    void include(int position, Money net) {
        Optional<IncomeOfAnother> relative = entry(position);
        if (relative.isEmpty()) {
            return;
        }
        included.put(position, net);
        relative.get().childMemberId().ifPresent(id -> {
            positionsByChild.computeIfAbsent(id, ignored -> new ArrayList<>()).add(position);
        });
    }

    List<Money> included() {
        return List.copyOf(included.values());
    }

    Money exemption(List<OtherSourceItem> items, Map<String, Money> grossByKind) {
        if (included.isEmpty()) {
            return Money.ZERO;
        }
        DividendInterestAllowance.DividendInterest annual = DividendInterestAllowance.of(lines.ctx(), items);
        for (int position : included.keySet()) {
            if (entry(position).orElseThrow().childMemberId().isEmpty()) {
                DividendInterestAllowance.DividendInterest item = DividendInterestAllowance.of(lines.ctx(), List.of(items.get(position)));
                included.merge(position, annual.share(item.base(), item.claimed()), Money::minus);
            }
        }
        positionsByChild.values().forEach(positions -> allocateInterest(positions, items, annual));
        if (positionsByChild.isEmpty()) {
            return Money.ZERO;
        }
        RuleId rule = lines.row(RuleSetIds.RS_OS_MINOR_CHILD);
        if (!lines.ctx().inRegime(rule, lines.version(rule)).applies()) {
            return Money.ZERO;
        }
        Money cap = TemporallyApportionedCap.apply(lines.ctx().rule(rule), lines.ctx().inputs().temporal(),
                new CapContext(Map.of())).value();
        Money total = Money.ZERO;
        for (Map.Entry<String, List<Integer>> child : positionsByChild.entrySet()) {
            List<Integer> positions = child.getValue();
            Money income = positions.stream().map(included::get).reduce(Money.ZERO, Money::plus).floorAtZero();
            Money exempt = Money.min(income, cap);
            lines.add(rule, StepKind.EXEMPTION, income, exempt, "Income of minor child " + child.getKey(),
                    new Reason(ReasonCodes.OS_FOR_THIS_ITEM, Map.of()));
            allocateNet(positions, exempt);
            allocate(positions, exempt, items, grossByKind);
            total = total.plus(exempt);
        }
        return total;
    }

    // Split the child's share against the remaining claims so a capped claim or rounding cannot change the child's total.
    private void allocateInterest(List<Integer> positions, List<OtherSourceItem> items, DividendInterestAllowance.DividendInterest annual) {
        DividendInterestAllowance.DividendInterest child = DividendInterestAllowance.of(lines.ctx(), positions.stream().map(items::get).toList());
        Money remaining = annual.share(child.base(), child.claimed());
        Money base = child.base();
        Money claimed = child.claimed();
        for (int position : positions) {
            if (remaining.equals(Money.ZERO)) {
                break;
            }
            DividendInterestAllowance.DividendInterest item = DividendInterestAllowance.of(lines.ctx(), List.of(items.get(position)));
            Money share = new DividendInterestAllowance.DividendInterest(base, claimed, remaining, false)
                    .share(item.base(), item.claimed());
            included.merge(position, share, Money::minus);
            remaining = remaining.minus(share);
            base = base.minus(item.base());
            claimed = claimed.minus(item.claimed());
        }
    }

    // SPI reports net income. The gross receipts used by Schedule OS can absorb more than that net.
    private void allocateNet(List<Integer> positions, Money remaining) {
        for (int position : positions) {
            Money net = included.get(position);
            Money share = Money.min(net.floorAtZero(), remaining);
            included.put(position, net.minus(share));
            remaining = remaining.minus(share);
        }
    }

    // Keep the original receipt in the trace, but carry only the taxable balance into every downstream calculation.
    private static void allocate(List<Integer> positions, Money remaining, List<OtherSourceItem> items,
            Map<String, Money> grossByKind) {
        for (int position : positions) {
            if (remaining.equals(Money.ZERO)) {
                break;
            }
            OtherSourceItem item = items.get(position);
            Money share = Money.min(remaining, item.received());
            items.set(position, new OtherSourceItem(item.kind(), item.received().minus(share), item.bankerCommission(),
                    item.interestExpense(), item.otherExpenditure(), item.payableOutsideIndiaUntaxed(), item.receivedOn(),
                    item.taxDeducted()));
            grossByKind.merge(item.kind().name(), share, Money::minus);
            remaining = remaining.minus(share);
        }
    }
}
