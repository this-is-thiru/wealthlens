package com.thiru.wealthlens.portfolio.charges.dto.response;

import java.time.LocalDate;
import java.util.Optional;

/**
 * What publishing a rate card would do to the cards on file (W-759).
 *
 * @param closes the open card of the same scope, as it is on file now; absent when the new card replaces none
 * @param closesOn the last day that card would price, the day before the new one starts; absent with it
 */
public record ChargeSchedulePreview(Optional<ChargeScheduleResponse> closes, Optional<LocalDate> closesOn) {
}
