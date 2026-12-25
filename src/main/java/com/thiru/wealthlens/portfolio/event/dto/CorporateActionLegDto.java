package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Input and response shape for one corporate action leg (W-540c2; ISO dates without {@code @JsonFormat}, W-403).
 */
public record CorporateActionLegDto(
        CorporateActionLegKind kind,
        String targetStockCode,
        String targetStockName,
        String targetIsin,
        String ratio,
        BigDecimal costSharePercent,
        LocalDate creditedOn,
        BigDecimal cashPerUnit,
        BigDecimal faceValueTo,
        BigDecimal callAmount,
        LocalDate callDueDate,
        LocalDate lapseDate
) {

    public static CorporateActionLegDto from(CorporateActionLegEntity entity) {
        return new CorporateActionLegDto(
                entity.getKind(),
                entity.getTargetStockCode(),
                entity.getTargetStockName(),
                entity.getTargetIsin(),
                entity.getRatio(),
                entity.getCostSharePercent(),
                entity.getCreditedOn(),
                entity.getCashPerUnit(),
                entity.getFaceValueTo(),
                entity.getCallAmount(),
                entity.getCallDueDate(),
                entity.getLapseDate());
    }

    public CorporateActionLegEntity toEntity(String corporateActionId, int legIndex) {
        CorporateActionLegEntity entity = new CorporateActionLegEntity();
        entity.setCorporateActionId(corporateActionId);
        entity.setLegIndex(legIndex);
        entity.setKind(kind);
        entity.setTargetStockCode(targetStockCode);
        entity.setTargetStockName(targetStockName);
        entity.setTargetIsin(targetIsin);
        entity.setRatio(ratio);
        entity.setCostSharePercent(costSharePercent);
        entity.setCreditedOn(creditedOn);
        entity.setCashPerUnit(cashPerUnit);
        entity.setFaceValueTo(faceValueTo);
        entity.setCallAmount(callAmount);
        entity.setCallDueDate(callDueDate);
        entity.setLapseDate(lapseDate);
        return entity;
    }
}
