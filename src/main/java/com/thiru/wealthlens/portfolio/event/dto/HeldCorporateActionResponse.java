package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDateTime;
import java.util.List;

/**
 * A corporate action on shares the caller held at one broker (W-710).
 *
 * @param holders whose shares it fell on there, by name (W-758)
 * @param appliedAt when it was applied to the holding there; absent while it is not
 * @param stillToCome whether the day it takes effect, its ex-date or else its record date, is after today (W-888)
 */
public record HeldCorporateActionResponse(CorporateActionResponse action, BrokerName brokerName, List<Holder> holders,
        LocalDateTime appliedAt, boolean stillToCome) {

    public HeldCorporateActionResponse {
        holders = List.copyOf(holders);
    }

    /** An account holder, by id and the name they go by now. */
    public record Holder(String accountHolderId, String accountHolderName) {
    }
}
