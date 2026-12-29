package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.StockFactRefusal.Reason;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/** A per-unit value on the historical unit basis, or a statement that the instrument was unlisted. */
public record InstrumentValuation(@NotBlank String stockCode, @NotNull LocalDate valuedOn,
                                  @Positive BigDecimal valuePerUnitRupees, @NotNull Basis basis,
                                  Optional<String> exchange, Optional<LocalDate> quotedOn) {

    public enum Basis {
        QUOTED_HIGH, NAV, NOT_LISTED
    }

    public InstrumentValuation {
        exchange = exchange == null ? Optional.empty() : exchange;
        quotedOn = quotedOn == null ? Optional.empty() : quotedOn;
        if (basis != null) {
            requireValueAsBasisSays(stockCode, valuedOn, valuePerUnitRupees, basis);
        }
        if (valuePerUnitRupees != null && valuePerUnitRupees.signum() <= 0) {
            throw StockFactRefusal.ofDay(Reason.VALUE_NOT_ABOVE_ZERO, stockCode, valuedOn,
                    "An instrument valuation needs a value per unit above zero");
        }
        if (exchange.isPresent() && exchange.get().isBlank()) {
            throw StockFactRefusal.ofDay(Reason.EXCHANGE_NOT_ACCEPTED, stockCode, valuedOn,
                    "An instrument valuation's exchange cannot be blank");
        }
        if (valuedOn != null && quotedOn.isPresent() && quotedOn.get().isAfter(valuedOn)) {
            throw StockFactRefusal.ofDay(Reason.QUOTED_TOO_LATE, stockCode, valuedOn, "quotedOn " + quotedOn.get() + " cannot be after valuedOn " + valuedOn);
        }
    }

    private static void requireValueAsBasisSays(String stockCode, LocalDate valuedOn, BigDecimal valuePerUnitRupees, Basis basis) {
        if ((basis == Basis.NOT_LISTED) != (valuePerUnitRupees == null)) {
            throw StockFactRefusal.ofDay(basis == Basis.NOT_LISTED ? Reason.VALUE_NOT_EXPECTED : Reason.VALUE_NEEDED, stockCode, valuedOn,
                    "Supply a value per unit for QUOTED_HIGH or NAV and omit it for NOT_LISTED");
        }
    }
}
