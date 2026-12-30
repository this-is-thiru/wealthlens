package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.shared.dto.NameLength;
import jakarta.validation.constraints.NotBlank;

/** A holder's name, to register one or rename it (W-502a). */
public record AccountHolderRequest(@NotBlank @NameLength String name) {
}
