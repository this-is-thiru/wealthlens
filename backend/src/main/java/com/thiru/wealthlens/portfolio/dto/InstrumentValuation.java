package com.thiru.wealthlens.portfolio.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;

/** A per-unit value on the historical unit basis, or a statement that the instrument was unlisted. */
public record InstrumentValuation(@NotBlank String stockCode, @NotNull LocalDate valuedOn,
                                  @Positive BigDecimal valuePerUnitRupees, @NotNull Basis basis) {

    public enum Basis {
        QUOTED_HIGH, NAV, NOT_LISTED
    }

    public InstrumentValuation {
        if (basis != null && (basis == Basis.NOT_LISTED) != (valuePerUnitRupees == null)) {
            throw new IllegalArgumentException("Supply a value per unit for QUOTED_HIGH or NAV and omit it for NOT_LISTED");
        }
        if (valuePerUnitRupees != null && valuePerUnitRupees.signum() <= 0) {
            throw new IllegalArgumentException("An instrument valuation needs a value per unit above zero");
        }
    }
}
