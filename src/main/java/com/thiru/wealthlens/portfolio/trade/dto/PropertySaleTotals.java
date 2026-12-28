package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * What the property sales a search finds add up to, over every page (W-837). The sums are of the figures {@link PropertySaleResponse}
 * shows, so a property received by gift, will or inheritance adds nothing to the cost; a gain is the tax side's to compute.
 */
public record PropertySaleTotals(long sales, double costRupees, double acquisitionExpensesRupees, double considerationRupees,
        double transferExpensesRupees) {

    public static PropertySaleTotals of(List<TradeOutcomeEntity> rows) {
        return new PropertySaleTotals(rows.size(), sum(rows, TradeOutcomeEntity::getOriginalBuyPrice),
                sum(rows, TradeOutcomeEntity::getBuyBrokerCharges), sum(rows, TradeOutcomeEntity::getSellPrice),
                sum(rows, TradeOutcomeEntity::getSellBrokerCharges));
    }

    private static double sum(List<TradeOutcomeEntity> rows, ToDoubleFunction<TradeOutcomeEntity> amount) {
        return TMoney.sum(rows.stream().map(amount::applyAsDouble).toList());
    }
}
