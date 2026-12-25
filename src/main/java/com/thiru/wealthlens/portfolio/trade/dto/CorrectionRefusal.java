package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.holding.dto.ShortSale;
import com.thiru.wealthlens.portfolio.trade.dto.enums.CorrectionRefusalReason;
import java.util.List;

/**
 * Why a trade could not be corrected, as facts (W-718).
 *
 * @param shortSales the sales left without shares, when that is the reason, else empty
 */
public record CorrectionRefusal(CorrectionRefusalReason reason, List<ShortSale> shortSales) {
}
