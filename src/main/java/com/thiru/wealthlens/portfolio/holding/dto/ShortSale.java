package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;

/** A sale the shares held on its day cannot cover (W-718). */
public record ShortSale(String transactionId, String stockCode, BrokerName brokerName, LocalDate date, double heldQuantity,
        double soldQuantity) {
}
