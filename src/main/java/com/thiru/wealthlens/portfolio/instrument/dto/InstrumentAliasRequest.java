package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * One alias the owner registers (W-440b, D-1055): the value as a broker's file writes it, and the stock code it names. The broker is
 * left out for an ISIN and named for every other kind; {@code InstrumentAliasService} refuses either the wrong way round. An ISIN may
 * carry the days it was the code's, both inclusive, either left out for open (W-521); no other kind has days.
 */
public record InstrumentAliasRequest(@NotNull InstrumentAliasKind kind, BrokerName brokerName, @NotBlank String value,
        @NotBlank String stockCode, LocalDate validFrom, LocalDate validTo) {

    /** How a report and a refusal name the alias: {@code ISIN INE… -> CODE}, or with the broker between. */
    public String describe() {
        return kind + (brokerName == null ? "" : " " + brokerName) + " " + value + " -> " + stockCode;
    }
}
