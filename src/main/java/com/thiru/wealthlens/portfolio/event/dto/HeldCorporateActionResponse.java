package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDateTime;

/**
 * A corporate action on shares the caller held at one broker (W-710).
 *
 * @param appliedAt when it was applied to the holding there; absent while it is not
 */
public record HeldCorporateActionResponse(CorporateActionResponse action, BrokerName brokerName, LocalDateTime appliedAt) {
}
