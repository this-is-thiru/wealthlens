package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.profitloss.dto.SoldStock;
import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Optional;

/**
 * What one sale took from one purchase, with its gain as the year's rows read it: {@link ComputedTax.Bucket} beside the stock, which the
 * engine is never told (W-762).
 *
 * @param stockCode null where the sale recorded none
 * @param stockName null where the sale recorded none
 * @param quantity the units sold out of that purchase
 * @param saleValue what they fetched, as recorded; the rules may read another, such as a stamp duty value
 * @param cost what they cost, as recorded; the rules may read another, such as a value of 31 January 2018
 */
public record RealisedSale(String stockCode, String stockName, double quantity, Money saleValue, Money cost, BucketFacts facts, Money gain,
        List<ComputedTax.Bucket.Charge> charges, Optional<String> term, Optional<String> termRow, Optional<Integer> monthsRead,
        Optional<String> leftOutBy) {

    static RealisedSale of(SoldStock sold, CapitalGainsInput.Bucket recorded, ComputedTax.Bucket read) {
        return new RealisedSale(sold.stockCode(), sold.stockName(), sold.quantity(), recorded.consideration(), recorded.cost(), read.facts(),
                read.gain(), read.charges(), read.term(), read.termRow(), read.monthsRead(), read.leftOutBy());
    }
}
