package com.thiru.wealthlens.portfolio.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** The business-trust units one call registers (W-600, D-1501): all of them or, on any refusal, none. */
public record InstrumentBusinessTrustListRequest(@NotEmpty List<@Valid InstrumentBusinessTrustRequest> trusts) {
}
