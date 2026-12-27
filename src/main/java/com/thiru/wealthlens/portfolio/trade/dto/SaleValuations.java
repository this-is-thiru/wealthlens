package com.thiru.wealthlens.portfolio.trade.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/** Identifies the instruments in a bucket and carries its dated values and not-listed dates on the sold unit basis. */
@NamedInterface(name = "gains", propagate = false)
public record SaleValuations(List<String> stockCodes, List<Observation> observations,
                             Map<LocalDate, String> unavailable, List<LocalDate> notListedOn,
                             Optional<OfferSale> offer, Optional<LotChoice> choice) {

    /** Transfer-date value for the sold quantity. */
    @NamedInterface(name = "gains", propagate = false)
    public record OfferSale(LocalDate transferredOn, LocalDate listedOn, String exchange, BigDecimal valueRupees) {
    }

    /** A stated acquisition history. A dated value replaces actual cost only when the holder chose it. */
    @NamedInterface(name = "gains", propagate = false)
    public record LotChoice(LocalDate acquiredOn, Optional<LocalDate> receivedOn, Optional<LocalDate> valuedOn,
                            Optional<BigDecimal> valueRupees) {
    }

    /** One dated value on the sold unit basis, optionally scoped to an exchange and its prior trading date. */
    @NamedInterface(name = "gains", propagate = false)
    public record Observation(LocalDate valuedOn, BigDecimal valueRupees,
                              Optional<String> exchange, Optional<LocalDate> quotedOn) {
        public Observation {
            exchange = exchange == null ? Optional.empty() : exchange;
            quotedOn = quotedOn == null ? Optional.empty() : quotedOn;
        }
    }

    public SaleValuations {
        stockCodes = List.copyOf(stockCodes);
        observations = List.copyOf(observations);
        unavailable = Map.copyOf(unavailable);
        notListedOn = notListedOn == null ? List.of() : List.copyOf(notListedOn);
    }
}
