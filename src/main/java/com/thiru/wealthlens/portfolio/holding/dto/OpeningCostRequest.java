package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.shared.dto.AmountLimit;

/** What the shares of an opening position cost (W-720): for one share, or for all of them. One of the two. */
public record OpeningCostRequest(@AmountLimit Double unitCost, @AmountLimit Double totalCost) {
}
