package com.thiru.wealthlens.portfolio.trade.service;

/**
 * One matched portion's charges and values, as {@code TradeOutcomeRecorder} computed them (scaled to the paisa), so
 * this carries figures and computes none.
 */
record TradeFigures(double buyBrokerCharges, double buyMiscCharges, double sellBrokerCharges,
        double sellMiscCharges, double totalBuyValue, double totalSellValue, double netProfit,
        double profitPercentage) {
}
