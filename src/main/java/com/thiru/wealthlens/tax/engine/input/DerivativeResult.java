package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.Map;

/**
 * One broker's result for the year from futures and options on a recognised stock exchange, as its tax report states it
 * (2025 s.66(31)(a), (33); 1961 s.43(5) proviso (d); W-622a). Entered as a total: the trades themselves are not held.
 *
 * @param broker the broker whose report it is, which a refusal names
 * @param resultBeforeCharges the profit, or as a negative amount the loss, before any charge
 * @param chargesByCode each charge the report states, by the charge catalogue's code; which are deducted is the rule
 *     data's ({@code RS-BUS-SPECULATION-CHARGE})
 */
public record DerivativeResult(String broker, Money resultBeforeCharges, Map<String, Money> chargesByCode) {

    public DerivativeResult {
        if (broker == null || broker.isBlank()) {
            throw new IllegalArgumentException("A futures and options result needs the broker whose report it is");
        }
        if (resultBeforeCharges == null || chargesByCode == null) {
            throw new IllegalArgumentException("The futures and options result from " + broker
                    + " needs its profit or loss before charges, and its charges, empty where there are none");
        }
        chargesByCode.forEach((code, amount) -> {
            if (code.isBlank() || amount.isLessThan(Money.ZERO)) {
                throw new IllegalArgumentException("Each charge in the futures and options result from " + broker
                        + " needs its code and an amount not below 0, but one was '" + code + "' " + amount);
            }
        });
        chargesByCode = Map.copyOf(chargesByCode);
    }
}
