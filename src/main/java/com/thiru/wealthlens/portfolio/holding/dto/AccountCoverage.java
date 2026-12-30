package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;

/** The dates one holder's files from one broker cover (W-723). */
public record AccountCoverage(BrokerName brokerName, String accountHolderId, CoverageTimelineAnswer coverage,
        String accountHolderName) {
}
