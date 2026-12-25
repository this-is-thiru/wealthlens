package com.thiru.wealthlens.portfolio.trade.dto;

import java.time.LocalDate;

/** The date of the latest trade the app holds in one stock, for one broker and holder (W-355a). */
public record StockLastTrade(String stockCode, LocalDate lastTradeDate) {
}
