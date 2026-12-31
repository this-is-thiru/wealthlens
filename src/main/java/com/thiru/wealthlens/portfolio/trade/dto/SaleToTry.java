package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

/** A delivery sale somebody is thinking of (W-957). The price is the person's own: no market price is stored. */
@NamedInterface(name = "gains", propagate = false)
public record SaleToTry(String stockCode, BrokerName brokerName, String exchangeName, Double quantity, Double price, LocalDate soldOn) {

    /** The same sale on another day. */
    public SaleToTry on(LocalDate day) {
        return new SaleToTry(stockCode, brokerName, exchangeName, quantity, price, day);
    }
}
