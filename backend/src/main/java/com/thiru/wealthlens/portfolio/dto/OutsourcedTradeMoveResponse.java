package com.thiru.wealthlens.portfolio.dto;

/** How many lots, transactions and trade-outcome rows of type OUTSOURCED left the login's own holder (W-505a; removed by W-507). */
public record OutsourcedTradeMoveResponse(int lots, int transactions, int tradeOutcomes) {
}
