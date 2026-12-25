package com.thiru.wealthlens.portfolio.instrument.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** The funds' shares one call registers (W-437a): all of them or, on any refusal, none. */
public record InstrumentFundSharesListRequest(@NotEmpty List<@Valid InstrumentFundSharesRequest> funds) {
}
