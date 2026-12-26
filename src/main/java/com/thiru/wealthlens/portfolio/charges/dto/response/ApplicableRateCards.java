package com.thiru.wealthlens.portfolio.charges.dto.response;

import java.util.Optional;

/** The two cards in force for a simulated event. Either can be missing independently. */
public record ApplicableRateCards(Optional<ChargeScheduleResponse> broker, Optional<ChargeScheduleResponse> statutory) {
}
