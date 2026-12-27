package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import java.time.LocalDate;
import java.util.Optional;

/**
 * What the next bill would be. For a user it runs through the first unbilled period to end from today on, an estimate because the
 * admin chooses when to run the cycle; for the admin, through the day asked about (W-754). It covers any period left unbilled before
 * it. No amount means no bill could be made, and the resolution says why.
 */
public record MaintenanceEstimate(LocalDate billedThrough, ChargeResolution resolution, Optional<Double> amount) {
}
