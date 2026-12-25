package com.thiru.wealthlens.portfolio.holding.dto;

import jakarta.validation.constraints.NotBlank;

/** The holder a merged holder's rows move to (W-502a, D-1273 C4a). */
public record AccountHolderMergeRequest(@NotBlank String intoId) {
}
