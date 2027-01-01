package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Income from other sources: the head, and the gross income chargeable by kind as the return lays it out (W-093a C1a,
 * D-658). Schedule OS prints its rows by kind — dividends, interest on savings, on deposits, family pension — not by
 * item, so the items of one kind are added together; what is deducted against them is read from their rows' lines.
 *
 * @param total the head's income
 * @param grossByKind the gross income chargeable, by kind: each entered item's kind by its name, and
 *     {@code PROVIDENT_FUND_INTEREST}, {@code GIFTS}, {@code BUSINESS_TRUST} and {@code LIFE_POLICY} for the sums
 *     entered apart from items; a kind not received is absent
 * @param derivedReceipts the income a rule derives from disposals
 * @param incomeOfOthers each relative’s taxable contribution in entry order for Schedule SPI
 * @param enteredItems the entered items as charged, the tax deducted from each counted as received (W-089d)
 */
public record OtherSourcesHead(Money total, Map<String, Money> grossByKind, List<DerivedReceipt> derivedReceipts,
        List<OtherSourceItem> enteredItems, List<Money> incomeOfOthers) implements NodeValue {

    /** One rule-selected income from a disposal, with its source position and dated item. */
    public record DerivedReceipt(int sourceBucket, OtherSourceItem item) {
        public DerivedReceipt {
            if (sourceBucket < 0 || item == null || item.receivedOn().isEmpty()) {
                throw new IllegalArgumentException("A derived receipt needs its source bucket and dated income");
            }
        }
    }

    public OtherSourcesHead(Money total, Map<String, Money> grossByKind) {
        this(total, grossByKind, List.of(), List.of(), List.of());
    }

    public static final String PROVIDENT_FUND_INTEREST = "PROVIDENT_FUND_INTEREST";

    public static final String GIFTS = "GIFTS";

    public static final String BUSINESS_TRUST = "BUSINESS_TRUST";

    public static final String LIFE_POLICY = "LIFE_POLICY";

    /** The kinds of the sums entered apart from items, beside each item's kind (W-489a3). */
    public static final Set<String> SUMS_APART_FROM_ITEMS = Set.of(PROVIDENT_FUND_INTEREST, GIFTS, BUSINESS_TRUST, LIFE_POLICY);

    public OtherSourcesHead {
        if (total == null || grossByKind == null || derivedReceipts == null || enteredItems == null) {
            throw new IllegalArgumentException("An other-sources head needs its total and its gross by kind, empty for none");
        }
        grossByKind = Map.copyOf(grossByKind);
        derivedReceipts = List.copyOf(derivedReceipts);
        enteredItems = List.copyOf(enteredItems);
        incomeOfOthers = List.copyOf(incomeOfOthers);
    }

    @Override
    public Money asMoney() {
        return total;
    }
}
