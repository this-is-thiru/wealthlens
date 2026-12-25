package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.time.LocalDate;
import java.util.List;

/** A corporate action as a caller reads it (W-358c2, D-857; facts and legs added W-540c2): its fields, not who recorded it. */
public record CorporateActionResponse(
        String id,
        String stockCode,
        String stockName,
        String toStockCode,
        String toStockName,
        String toIsin,
        CorporateActionType type,
        AssetType assetType,
        String description,
        LocalDate recordDate,
        LocalDate exDate,
        LocalDate allotmentDate,
        LocalDate announcementDate,
        LocalDate windowOpens,
        LocalDate windowCloses,
        LocalDate windowSettles,
        int priority,
        String actionPrice,
        String ratio,
        DemergerDetail demergerDetail,
        List<CorporateActionLegDto> legs
) {

    public static CorporateActionResponse from(CorporateActionEntity entity) {
        return from(entity, List.of());
    }

    public static CorporateActionResponse from(CorporateActionEntity entity, List<CorporateActionLegEntity> legs) {
        List<CorporateActionLegDto> legDtos = legs == null ? List.of() : legs.stream().map(CorporateActionLegDto::from).toList();
        return new CorporateActionResponse(
                entity.getId(), entity.getStockCode(), entity.getStockName(), entity.getToStockCode(), entity.getToStockName(),
                entity.getToIsin(), entity.getType(), entity.getAssetType(), entity.getDescription(), entity.getRecordDate(),
                entity.getExDate(), entity.getAllotmentDate(), entity.getAnnouncementDate(), entity.getWindowOpens(),
                entity.getWindowCloses(), entity.getWindowSettles(), entity.getPriority(), entity.getActionPrice(),
                entity.getRatio(), entity.getDemergerDetail(), legDtos);
    }
}
