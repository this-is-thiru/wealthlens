package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.List;
import org.springframework.modulith.NamedInterface;

/**
 * One broker and holder's portfolio data was reset (W-586g g3, D-1474 C5): published in the reset's transaction so tax
 * drafts for the affected financial years are marked stale without inventing a holding-correction id.
 *
 * @param email the login whose broker-and-holder data was reset
 * @param accountHolderId the holder whose broker data was reset
 * @param brokerName the broker whose data was reset
 * @param financialYears the financial years, as labels such as {@code 2023-2024}, whose P&L was refolded
 */
@NamedInterface(name = "holdings", propagate = false)
public record HoldingsReset(String email, String accountHolderId, BrokerName brokerName, List<String> financialYears) {

    public HoldingsReset {
        financialYears = List.copyOf(financialYears);
    }
}
