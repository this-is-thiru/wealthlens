package com.thiru.wealthlens.portfolio.holding.dto;

/** What the shares of an opening position cost (W-720): for one share, or for all of them. One of the two. */
public record OpeningCostRequest(Double unitCost, Double totalCost) {
}
