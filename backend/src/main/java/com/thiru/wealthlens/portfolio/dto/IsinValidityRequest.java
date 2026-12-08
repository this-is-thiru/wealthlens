package com.thiru.wealthlens.portfolio.dto;

import java.time.LocalDate;

/**
 * The days a registered ISIN was its code's (W-521, D-1298), both inclusive; either left out for open, both left out to reopen it.
 * Set by the owner from a corporate action's notice, so a code that changed ISIN answers one on every day.
 */
public record IsinValidityRequest(LocalDate validFrom, LocalDate validTo) {
}
