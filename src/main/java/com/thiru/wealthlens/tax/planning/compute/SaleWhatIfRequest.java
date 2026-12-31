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
 * A sale to try on a draft (W-957).
 *
 * @param price what one unit would fetch, as the person puts it: the app stores no market price
 * @param soldOn the day of the sale, from today to the year's last; today where none is given
 */
public record SaleWhatIfRequest(@NotBlank String stockCode, @NotNull BrokerName brokerName, @NotBlank String exchangeName,
        @NotNull @Positive Double quantity, @NotNull @Positive BigDecimal price, LocalDate soldOn) {

    SaleToTry on(LocalDate day) {
        return new SaleToTry(stockCode, brokerName, exchangeName, Optional.of(quantity), price.doubleValue(), day);
    }
}
