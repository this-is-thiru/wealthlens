package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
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
 * @param underlying what a fund or an exchange-traded fund holds, which it must state; left out for every other kind, whose kind says it (W-784)
 * @param identifiers the ones to add, or an ISIN on file with the days it was the instrument's; those on file and not sent stay
 * @param bondFacts a bond's; left out to keep what is on file, as for every other kind
 * @param maturesOn a bond's or gold bond's day, left out to keep what is on file: eight years from the RBI's issue of a gold bond, not from
 *         its credit
 */
public record InstrumentConfirmationRequest(@NotBlank String stockCode, @NotBlank String name, @NotNull InstrumentKind kind, String category,
        Underlying underlying, @NotNull List<@Valid Identifier> identifiers, BondFacts bondFacts, LocalDate maturesOn) {

    /** One ISIN, exchange symbol or broker's own name; only a broker's own names a broker, and only an ISIN has days. */
    public record Identifier(@NotNull InstrumentAliasKind kind, BrokerName brokerName, @NotBlank String value, LocalDate validFrom,
            LocalDate validTo) {

        public InstrumentAliasRequest of(String stockCode) {
            return new InstrumentAliasRequest(kind, brokerName, value, stockCode, validFrom, validTo);
        }
    }
}
