package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.Set;

/**
 * What a caller narrows the corporate actions on shares they held to (W-758). Each part is optional; an action matches when it matches
 * every part given.
 *
 * @param applied true for those applied already, false for those still to apply
 */
public record HeldCorporateActionFilter(Boolean applied, String stockCode, BrokerName brokerName, String accountHolderId) {

    /** @param holderIds whose shares the action fell on at the broker */
    public boolean matches(String stock, BrokerName broker, Set<String> holderIds, boolean isApplied) {
        return (applied == null || applied == isApplied)
                && (stockCode == null || stockCode.equals(stock))
                && (brokerName == null || brokerName == broker)
                && (accountHolderId == null || holderIds.contains(accountHolderId));
    }
}
