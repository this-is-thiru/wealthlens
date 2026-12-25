package com.thiru.wealthlens.portfolio.trade.dto.analytics;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The trades sharing one broker, exchange, asset type or month.
 *
 * @param name what they share; a month as {@code yyyy-MM}. Left out of the answer for trades that record none
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TradeActivityGroup(String name, long buys, long sells, double boughtRupees, double soldRupees) {
}
