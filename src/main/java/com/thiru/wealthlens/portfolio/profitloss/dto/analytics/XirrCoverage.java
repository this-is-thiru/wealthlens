package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import java.util.List;

/** Counts distinct stocks. Each omitted stock appears under exactly one reason, in stock code order. */
public record XirrCoverage(int includedStocks, int excludedStocks, List<String> missingPrice, List<String> incompleteHistory,
        List<String> cashNotRecorded, List<String> noCashFlow) {
}
