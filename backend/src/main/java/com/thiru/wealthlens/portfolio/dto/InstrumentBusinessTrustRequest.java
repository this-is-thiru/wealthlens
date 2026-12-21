package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.BusinessTrustKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** One business-trust unit's stock code and registered kind (W-600, D-1501). */
public record InstrumentBusinessTrustRequest(@NotBlank String stockCode, @NotNull BusinessTrustKind kind) {
}
