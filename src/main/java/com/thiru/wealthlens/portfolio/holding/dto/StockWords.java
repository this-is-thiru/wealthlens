package com.thiru.wealthlens.portfolio.holding.dto;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Words typed to find a stock among rows already read: a row matches when each word is in its stock's code or name, whatever its case (W-832).
 *
 * @param text what was typed; every stock matches a blank or absent one
 */
public record StockWords(String text) {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    public boolean areIn(String stockCode, String stockName) {
        if (text == null || text.isBlank()) {
            return true;
        }
        String stock = (stockCode + "\n" + stockName).toLowerCase(Locale.ROOT);
        return WHITESPACE.splitAsStream(text.strip().toLowerCase(Locale.ROOT)).allMatch(stock::contains);
    }
}
