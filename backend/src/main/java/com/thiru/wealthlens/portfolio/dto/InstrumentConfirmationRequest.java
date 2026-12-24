package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.InstrumentKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** What the owner confirms of one instrument (W-650b); its asset type follows from the kind, so it is not asked. */
public record InstrumentConfirmationRequest(@NotBlank String name, @NotNull InstrumentKind kind) {
}
