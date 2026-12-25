package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.List;

/**
 * The splits, bonuses and demergers a trade must follow, published before the trade is recorded (W-540d3c, W-540 C5): instead of
 * the trade waiting, {@code portfolio.event} applies each, in this order, inside the trade's transaction. Ids, not entities: the event
 * names the actions, and the module that applies them reads them.
 */
public record CorporateActionsDue(String email, BrokerName brokerName, List<String> corporateActionIds) {

    public CorporateActionsDue {
        corporateActionIds = List.copyOf(corporateActionIds);
    }
}
