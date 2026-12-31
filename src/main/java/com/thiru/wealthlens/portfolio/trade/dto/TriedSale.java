package com.thiru.wealthlens.portfolio.trade.dto;

import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * A sale while it is tried (W-957).
 *
 * @param transactionId the id it is recorded under until it is undone, which each lot it sold names
 * @param chargesPriced whether the rate cards on file priced it in full
 * @param fundSharesFrom the year, such as {@code 2025-2026}, whose holdings shares the fund was given for the sale's own year, which has
 *     none registered; empty where nothing was estimated
 */
@NamedInterface(name = "gains", propagate = false)
public record TriedSale(String transactionId, boolean chargesPriced, Optional<String> fundSharesFrom) {
}
