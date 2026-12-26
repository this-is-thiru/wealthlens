package com.thiru.wealthlens.portfolio.instrument.service.parser;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;

/**
 * One row of an official list (W-650c).
 *
 * @param kind null where the list does not say, as BSE's does not
 * @param category what a fund invests in, in the list's own words; null for the rest
 * @param underlying what a fund holds; null where the words do not settle it, and for the rest
 * @param identifierKind what {@code identifier} is; null where the list has only the ISIN, as AMFI's does
 */
public record ListedInstrument(InstrumentList list, String isin, String name, InstrumentKind kind, String category, Underlying underlying,
        InstrumentAliasKind identifierKind, String identifier) {
}
