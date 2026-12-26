package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import org.springframework.util.StringUtils;

/** What a caller narrows the holding corrections to (W-727). Each part is optional and an empty one is as if left out; a correction kept matches every part given. */
public record HoldingCorrectionFilter(String stockCode, BrokerName brokerName, String accountHolderId) {

    public HoldingCorrectionFilter {
        stockCode = StringUtils.hasText(stockCode) ? stockCode.strip() : null;
        accountHolderId = StringUtils.hasText(accountHolderId) ? accountHolderId : null;
    }
}
