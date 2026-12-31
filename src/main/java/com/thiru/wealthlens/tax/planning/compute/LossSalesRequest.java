package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.SaleToTry;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Holdings to try selling for their losses (W-960).
 *
 * @param holdings at most twenty, each once
 * @param soldOn the day of every sale, from today to the year's last; today where none is given
 */
public record LossSalesRequest(@NotEmpty @Size(max = 20) List<@NotNull @Valid PricedHolding> holdings, LocalDate soldOn) {

    /**
     * One holding.
     *
     * @param quantity the units to sell; every one that can be sold where none is given
     * @param price what one unit would fetch, as the person puts it
     */
    public record PricedHolding(@NotBlank String stockCode, @NotNull BrokerName brokerName, @NotBlank String exchangeName,
            @Positive Double quantity, @NotNull @Positive BigDecimal price) {

        SaleToTry on(LocalDate day) {
            return new SaleToTry(stockCode, brokerName, exchangeName, Optional.ofNullable(quantity), price.doubleValue(), day);
        }
    }
}
