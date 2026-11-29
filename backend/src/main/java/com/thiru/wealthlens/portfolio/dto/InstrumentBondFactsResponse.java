package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.entity.InstrumentBondFactsEntity;

/** A bond's registered facts as the owner reads them back (W-437c). */
public record InstrumentBondFactsResponse(String stockCode, boolean listed, boolean marketLinked) {

    public static InstrumentBondFactsResponse from(InstrumentBondFactsEntity row) {
        return new InstrumentBondFactsResponse(row.getStockCode(), row.isListed(), row.isMarketLinked());
    }
}
