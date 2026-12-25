package com.thiru.wealthlens.portfolio.holding.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.holding.entity.HoldingCorrectionEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * One holding correction a caller may read (W-540d2b): the key the rebuild changed, the date its replay covered from, and the
 * quantity and realised gain per financial year before and after. A read model naming its fields, never the stored entity
 * (W-358c2). {@code createdAt} is a datetime, so it is written by {@code WireTimeFormat} with a {@code Z} and carries no
 * {@code @JsonFormat} (W-403).
 */
@Data
@NoArgsConstructor
@ToString
public class HoldingCorrectionResponse {

    private String id;
    private String stockCode;
    private BrokerName brokerName;
    private String accountHolderId;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    private LocalDate fromDate;

    private double quantityBefore;
    private double quantityAfter;
    private Map<String, Double> realisedGainBefore = new LinkedHashMap<>();
    private Map<String, Double> realisedGainAfter = new LinkedHashMap<>();
    private LocalDateTime createdAt;

    public static HoldingCorrectionResponse from(HoldingCorrectionEntity entity) {
        HoldingCorrectionResponse response = new HoldingCorrectionResponse();
        response.id = entity.getId();
        response.stockCode = entity.getStockCode();
        response.brokerName = entity.getBrokerName();
        response.accountHolderId = entity.getAccountHolderId();
        response.fromDate = entity.getFromDate();
        response.quantityBefore = entity.getQuantityBefore();
        response.quantityAfter = entity.getQuantityAfter();
        response.realisedGainBefore = new LinkedHashMap<>(entity.getRealisedGainBefore());
        response.realisedGainAfter = new LinkedHashMap<>(entity.getRealisedGainAfter());
        response.createdAt = entity.getAuditMetadata() == null ? null : entity.getAuditMetadata().getCreatedAt();
        return response;
    }
}
