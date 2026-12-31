package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.rules.money.Money;

/**
 * Income somebody else reported and the entries lack (W-324, W-942).
 *
 * @param rule the row it is taxed under
 * @param entered what the entries hold of its kind
 * @param omitted what they lack, above nil
 */
public record OmittedIncome(OtherSourceKind kind, String rule, Money entered, Money omitted) {
}
