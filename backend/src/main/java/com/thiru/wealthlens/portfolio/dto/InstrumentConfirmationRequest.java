package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

/**
 * What the owner confirms of one instrument (W-650c); its asset type follows from the kind, so it is not asked. A proposal answers in this
 * shape, so the owner sends back what they accept.
 *
 * @param category what a fund invests in, in its list's own words; left out for every other kind
 * @param identifiers the ones to add; those on file stay
 */
public record InstrumentConfirmationRequest(@NotBlank String stockCode, @NotBlank String name, @NotNull InstrumentKind kind, String category,
        @NotNull List<@Valid Identifier> identifiers) {

    /** One ISIN, exchange symbol or broker's own name; only a broker's own names a broker, and only an ISIN has days. */
    public record Identifier(@NotNull InstrumentAliasKind kind, BrokerName brokerName, @NotBlank String value, LocalDate validFrom,
            LocalDate validTo) {

        public InstrumentAliasRequest of(String stockCode) {
            return new InstrumentAliasRequest(kind, brokerName, value, stockCode, validFrom, validTo);
        }
    }
}
