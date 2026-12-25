package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingDifferenceKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;

/**
 * One place where a holding replayed from its trades differs from what is stored (W-540d1a): a figure, a lot or row one side
 * lacks ({@code "absent"}), or a holding not replayed.
 *
 * @param id the lot's buy transaction or the sale's transaction; the holding's stock code for {@code NOT_REPLAYED}
 * @param field the fact that differs
 * @param hasV1OrFlowlessTrade the holding holds a trade recorded by the removed V1 flow, or before trades recorded their flow
 *     (2026-11-12, W-283a1): V1 merged a day's buys into one lot and priced no sale, so a difference there is read against V1's
 *     rules (W-540d1 Revision 1)
 */
public record HoldingDifference(String stockCode, BrokerName brokerName, String accountHolderId, HoldingDifferenceKind kind,
        String id, String field, String stored, String replayed, boolean hasV1OrFlowlessTrade) {
}
