package com.thiru.wealthlens.portfolio.holding.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.Optional;

/**
 * A {@link HoldingDifference} as an admin reads it, with the names behind its code and id (W-854).
 *
 * @param stockName the name on file; empty for a stock with none
 * @param accountHolderName empty where the holder is no longer on file
 */
public record NamedHoldingDifference(@JsonUnwrapped HoldingDifference difference, Optional<String> stockName,
        Optional<String> accountHolderName) {
}
