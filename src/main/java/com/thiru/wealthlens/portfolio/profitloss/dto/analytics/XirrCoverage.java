package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import java.util.List;
import java.util.Map;

/**
 * Counts distinct stocks. Each omitted stock appears under exactly one reason, in stock code order.
 *
 * @param stockNames the name on file of each omitted stock, by its code; one with no name on file is absent (W-840)
 */
public record XirrCoverage(int includedStocks, int excludedStocks, List<String> missingPrice, List<String> incompleteHistory,
        List<String> cashNotRecorded, List<String> noCashFlow, Map<String, String> stockNames) {
}
