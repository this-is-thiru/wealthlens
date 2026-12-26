package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import java.time.LocalDate;
import java.util.Optional;

/** The next uncovered billing period. Its end is an estimate because the admin chooses when to run the cycle. */
public record MaintenanceEstimate(LocalDate billedThrough, ChargeResolution resolution, Optional<Double> amount) {
}
