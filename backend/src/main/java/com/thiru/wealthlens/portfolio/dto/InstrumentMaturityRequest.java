package com.thiru.wealthlens.portfolio.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** The day one instrument matures (W-540q12, D-1628), under the stock code its trades are stored under. */
public record InstrumentMaturityRequest(@NotBlank String stockCode, @NotNull LocalDate maturesOn) {
}
