package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.BusinessTrustKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentBusinessTrustEntity;

/** A business-trust unit's registered kind as the owner reads it back (W-600, D-1501). */
public record InstrumentBusinessTrustResponse(String stockCode, BusinessTrustKind kind) {

    public static InstrumentBusinessTrustResponse from(InstrumentBusinessTrustEntity row) {
        return new InstrumentBusinessTrustResponse(row.getStockCode(), row.getKind());
    }
}
