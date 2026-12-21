package com.thiru.wealthlens.portfolio.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Identifies the instruments in a bucket and carries its dated values and not-listed dates on the sold unit basis. */
public record SaleValuations(List<String> stockCodes, Map<LocalDate, BigDecimal> valuesRupees,
                             Map<LocalDate, String> unavailable, List<LocalDate> notListedOn) {

    public SaleValuations {
        stockCodes = List.copyOf(stockCodes);
        valuesRupees = Map.copyOf(valuesRupees);
        unavailable = Map.copyOf(unavailable);
        notListedOn = notListedOn == null ? List.of() : List.copyOf(notListedOn);
    }
}
