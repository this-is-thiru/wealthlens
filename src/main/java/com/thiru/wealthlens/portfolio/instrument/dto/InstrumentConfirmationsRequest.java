package com.thiru.wealthlens.portfolio.instrument.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** The instruments the owner confirms in one go (W-650c): all of them, or none where one is refused. */
public record InstrumentConfirmationsRequest(@NotEmpty List<@Valid InstrumentConfirmationRequest> instruments) {
}
