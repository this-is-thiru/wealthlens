package com.thiru.wealthlens.portfolio.holding.dto;

import jakarta.validation.constraints.NotBlank;

/** A holder's name, to register one or rename it (W-502a). */
public record AccountHolderRequest(@NotBlank String name) {
}
