package com.thiru.wealthlens.portfolio.profitloss.dto;

import org.springframework.modulith.NamedInterface;

/**
 * What one sale took from one purchase, for showing it by name beside its gain (W-762).
 *
 * @param stockCode null where the sale recorded none
 * @param stockName as the trade recorded it; null where it recorded none
 * @param quantity the units sold out of that purchase
 * @param saleTransactionId the sale's own trade; null where the row names none, as a property's does
 * @param sourceLotId the purchase's lot as the sale found it; null where the row names none
 */
@NamedInterface(name = "gains", propagate = false)
public record SoldStock(String stockCode, String stockName, double quantity, String saleTransactionId, String sourceLotId) {
}
