package com.thiru.wealthlens.portfolio.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** The maturities one call registers (W-540q12): all of them or, on any refusal, none. */
public record InstrumentMaturityListRequest(@NotEmpty List<@Valid InstrumentMaturityRequest> maturities) {
}
