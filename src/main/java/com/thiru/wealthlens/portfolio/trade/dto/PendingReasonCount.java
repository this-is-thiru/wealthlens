package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;

/**
 * How many of the caller's trades wait for one reason (W-712); a reason nothing waits for is not listed.
 *
 * @param valueRupees their quantities at their prices, bought and sold alike, before charges (W-738)
 */
public record PendingReasonCount(PendingReasonCode reasonCode, long count, double valueRupees) {
}
