package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** What a correction can change of a trade, as it stood before or after one (W-716). */
public record TradeFields(Double quantity, Double price, LocalDate transactionDate, TradeNature tradeNature, LocalDateTime voidedAt) {
}
