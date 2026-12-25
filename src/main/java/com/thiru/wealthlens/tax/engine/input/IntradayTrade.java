package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;

/**
 * One instrument's shares bought and sold on one day without delivery, as {@code portfolio} recorded them (W-448): a speculative
 * transaction (2025 s.66(31); 1961 s.43(5)), so income of the business head and never a capital gain. It carries amounts only;
 * which charges are deducted is the rule data's ({@code RS-BUS-SPECULATION-CHARGE}).
 *
 * @param stockCode the instrument, for a refusal to name
 * @param tradedOn the day it was bought and sold
 * @param consideration what the sales fetched
 * @param cost what the shares sold cost
 * @param charges every charge on either side, by code; may be empty, never null
 */
public record IntradayTrade(String stockCode, LocalDate tradedOn, Money consideration, Money cost,
        List<CapitalGainsInput.Charge> charges) {

    public IntradayTrade {
        if (stockCode == null || stockCode.isBlank() || tradedOn == null || consideration == null || cost == null
                || charges == null) {
            throw new IllegalArgumentException("An intraday trade needs its instrument, day, sale value, cost and charges;"
                    + " pass an empty list for no charges");
        }
        if (consideration.isLessThan(Money.ZERO) || cost.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("The intraday trade of " + stockCode + " on " + tradedOn
                    + " has a negative sale value or cost: " + consideration + ", " + cost);
        }
        charges = List.copyOf(charges);
    }
}
