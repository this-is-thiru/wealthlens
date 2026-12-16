package com.thiru.wealthlens.corporate.dto;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.corporate.entity.StagedCorporateActionEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One staged exchange corporate action as an admin reviews it (W-540q1); never an entity. */
public record StagedCorporateActionResponse(
        String id,
        String sourceExchange,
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

    public static StagedCorporateActionResponse from(StagedCorporateActionEntity row) {
        return new StagedCorporateActionResponse(row.getId(), row.getSourceExchange(), row.getStockCode(), row.getIsin(),
                row.getCompanyName(), row.getRawPurpose(), row.getExDate(), row.getRecordDate(), row.getProposedType(),
                row.getProposedPayloadJson(), row.getStatus(), row.getPromotedActionId(), row.getReviewNote(),
                row.getAuditMetadata() == null ? null : row.getAuditMetadata().getCreatedAt());
    }
}
