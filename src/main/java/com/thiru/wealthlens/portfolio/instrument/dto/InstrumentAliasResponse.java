package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;

/** A registered alias as the owner reads it back (W-440b); an ISIN with its days, null at an open end (W-521). */
public record InstrumentAliasResponse(InstrumentAliasKind kind, BrokerName brokerName, String value, String stockCode,
        LocalDate validFrom, LocalDate validTo) {

    public static InstrumentAliasResponse from(InstrumentAliasEntity alias) {
        return new InstrumentAliasResponse(alias.getKind(), alias.getBrokerName(), alias.getValue(), alias.getStockCode(),
                alias.getValidFrom(), alias.getValidTo());
    }
}
