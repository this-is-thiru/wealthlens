package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * A delivery sale somebody is thinking of (W-957). The price is the person's own: no market price is stored.
 *
 * @param quantity the units; empty for every unit that can be sold that day
 */
@NamedInterface(name = "gains", propagate = false)
public record SaleToTry(String stockCode, BrokerName brokerName, String exchangeName, Optional<Double> quantity, Double price,
        LocalDate soldOn) {

    /** The same sale on another day. */
    public SaleToTry on(LocalDate day) {
        return new SaleToTry(stockCode, brokerName, exchangeName, quantity, price, day);
    }

    /** The same sale of so many units. */
    public SaleToTry of(double units) {
        return new SaleToTry(stockCode, brokerName, exchangeName, Optional.of(units), price, soldOn);
    }
}
