package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;

/**
 * Each regime on the same inputs, and the one the rules choose.
 *
 * @param chosen the regime's code
 * @param mode how it was chosen
 * @param priced each candidate and its bill
 * @param standings how every regime of the year stands for the person, a barred one with its reason (W-082e)
 */
public record RegimeComparison(String chosen, String mode, List<Priced> priced, List<RegimeStanding> standings) {

    /** One regime's bill. */
    public record Priced(String regime, Money bill) {
    }
}
