package com.thiru.wealthlens.portfolio.profitloss.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;

/** One sale row whose lot cost is unknown, listed beside P&amp;L figures so the caller sees what was left out (W-586c). */
public record UnknownCostSale(
        String id,
        String stockCode,
        LocalDate sellDate,
        double quantity,
        double saleValue,
        String stockName,
        BrokerName brokerName,
        String accountHolderId) {
}
