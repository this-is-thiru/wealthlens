package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;

/** How many of the caller's trades wait for one reason (W-712); a reason nothing waits for is not listed. */
public record PendingReasonCount(PendingReasonCode reasonCode, long count) {
}
