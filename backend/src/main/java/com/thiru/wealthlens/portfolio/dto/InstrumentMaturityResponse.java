package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.entity.InstrumentMaturityEntity;
import java.time.LocalDate;

/** An instrument's registered maturity as the owner reads it back (W-540q12). */
public record InstrumentMaturityResponse(String stockCode, LocalDate maturesOn) {

    public static InstrumentMaturityResponse from(InstrumentMaturityEntity row) {
        return new InstrumentMaturityResponse(row.getStockCode(), row.getMaturesOn());
    }
}
