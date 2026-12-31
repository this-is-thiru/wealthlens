package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.SaleToTry;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * A sale to try on a day of the draft's year and on a day of the next (W-965).
 *
 * @param price what one unit would fetch on either day, as the person puts it
 * @param soldOn the day in the draft's year, from today; today where none is given
 * @param soldNextYearOn the day in the next tax year; its first where none is given
 */
public record SaleAcrossYearsRequest(@NotBlank String stockCode, @NotNull BrokerName brokerName, @NotBlank String exchangeName,
        @NotNull @Positive Double quantity, @NotNull @Positive BigDecimal price, LocalDate soldOn, LocalDate soldNextYearOn) {

    SaleToTry on(LocalDate day) {
        return new SaleToTry(stockCode, brokerName, exchangeName, Optional.of(quantity), price.doubleValue(), day);
    }
}
