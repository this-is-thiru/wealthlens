package com.thiru.wealthlens.portfolio.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** The bonds' facts one call registers (W-437c): all of them or, on any refusal, none. */
public record InstrumentBondFactsListRequest(@NotEmpty List<@Valid InstrumentBondFactsRequest> bonds) {
}
