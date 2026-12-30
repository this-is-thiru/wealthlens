package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import lombok.With;

/**
 * A sale the shares held on its day cannot cover (W-718).
 *
 * @param stockName the stock's name on file (W-927); null while it has none, and until the refusal reads it
 */
public record ShortSale(String transactionId, String stockCode, BrokerName brokerName, LocalDate date, double heldQuantity,
        double soldQuantity, @With String stockName) {
}
