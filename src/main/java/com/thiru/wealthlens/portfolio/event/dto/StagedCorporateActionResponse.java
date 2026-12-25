package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.entity.StagedCorporateActionEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One staged exchange corporate action as an admin reviews it (W-540q1); never an entity.
 *
 * @param exchangeCode what the exchange calls the stock: NSE's symbol or BSE's number
 * @param stockCode the stock on file that is, null while none is registered to it; such a row cannot be promoted (W-650e)
 */
public record StagedCorporateActionResponse(
        String id,
        String sourceExchange,
        String exchangeCode,
        String stockCode,
        String isin,
        String companyName,
        String rawPurpose,
        LocalDate exDate,
        LocalDate recordDate,
        CorporateActionType proposedType,
        String proposedPayloadJson,
        StagedCorporateActionStatus status,
        String promotedActionId,
        String reviewNote,
        LocalDateTime createdAt) {

    public static StagedCorporateActionResponse of(StagedCorporateActionEntity row, String stockCode, String isin) {
        return new StagedCorporateActionResponse(row.getId(), row.getSourceExchange(), row.getExchangeCode(), stockCode, isin,
                row.getCompanyName(), row.getRawPurpose(), row.getExDate(), row.getRecordDate(), row.getProposedType(),
                row.getProposedPayloadJson(), row.getStatus(), row.getPromotedActionId(), row.getReviewNote(),
                row.getAuditMetadata() == null ? null : row.getAuditMetadata().getCreatedAt());
    }
}
