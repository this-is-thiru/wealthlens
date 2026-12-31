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
    private final Map<String, Money> netByChild = new LinkedHashMap<>();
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
        entry(position).flatMap(IncomeOfAnother::childMemberId).ifPresent(id -> {
            netByChild.merge(id, net, Money::plus);
            positionsByChild.computeIfAbsent(id, ignored -> new ArrayList<>()).add(position);
        });
    }

    Money exemption(List<OtherSourceItem> items, Map<String, Money> grossByKind) {
        if (netByChild.isEmpty()) {
            return Money.ZERO;
        }
        RuleId rule = lines.row(RuleSetIds.RS_OS_MINOR_CHILD);
        if (!lines.ctx().inRegime(rule, lines.version(rule)).applies()) {
            return Money.ZERO;
        }
        Money cap = TemporallyApportionedCap.apply(lines.ctx().rule(rule), lines.ctx().inputs().temporal(),
                new CapContext(Map.of())).value();
        DividendInterestAllowance.DividendInterest annual = DividendInterestAllowance.of(lines.ctx(), items);
        Money total = Money.ZERO;
        for (Map.Entry<String, Money> child : netByChild.entrySet()) {
            List<Integer> positions = positionsByChild.get(child.getKey());
            DividendInterestAllowance.DividendInterest interest = DividendInterestAllowance.of(lines.ctx(),
                    positions.stream().map(items::get).toList());
            Money income = child.getValue().minus(annual.share(interest.base(), interest.claimed())).floorAtZero();
            Money exempt = Money.min(income, cap);
            lines.add(rule, StepKind.EXEMPTION, income, exempt, "Income of minor child " + child.getKey(),
                    new Reason(ReasonCodes.OS_FOR_THIS_ITEM, Map.of()));
            allocate(positions, exempt, items, grossByKind);
            total = total.plus(exempt);
        }
        return total;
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
