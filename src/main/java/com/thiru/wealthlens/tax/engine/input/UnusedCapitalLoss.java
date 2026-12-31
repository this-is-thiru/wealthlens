package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;

/**
 * What a year leaves unused of one year's capital loss, for the years after it (W-964). The two terms are apart because a long-term loss
 * meets long-term gains alone.
 *
 * @param arose the tax year the loss arose in
 * @param shortTerm the short-term loss left
 * @param longTerm the long-term loss left
 * @param lastUsableIn the last tax year the law lets it be used in
 */
public record UnusedCapitalLoss(TaxYearId arose, Money shortTerm, Money longTerm, TaxYearId lastUsableIn) {

    /** The loss as a later year's ledger holds it, its return taken to be filed in time. */
    public CarriedCapitalLoss carried() {
        return new CarriedCapitalLoss(shortTerm, longTerm, Money.ZERO, Money.ZERO, true);
    }
}
