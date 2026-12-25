package com.thiru.wealthlens.portfolio.holding.dto;

import jakarta.validation.constraints.NotBlank;

/** Confirmation body for resetting one broker and holder's portfolio data (W-586g g3, D-1473 C1). */
public record BrokerHolderResetRequest(@NotBlank String confirmHolderName) {
}
