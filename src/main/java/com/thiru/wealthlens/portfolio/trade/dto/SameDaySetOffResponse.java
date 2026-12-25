package com.thiru.wealthlens.portfolio.trade.dto;

import java.util.List;

/**
 * What setting a day off changed (W-641).
 *
 * @param intradayQuantity how much became intraday on each side; nil where the day had nothing left to set off
 * @param corrections one a trade changed
 */
public record SameDaySetOffResponse(double intradayQuantity, List<TradeAmendmentResponse> corrections) {
}
