package com.thiru.wealthlens.portfolio.holding.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.With;

/** One security movement as recorded (W-540h1); never an entity. */
public record SecurityMovementResponse(String id, String accountHolderId, BrokerName brokerName, AssetType assetType,
        String stockCode, String stockName, String isin, MovementDirection direction, MovementReasonCode reasonCode,
        Integer depositoryCode, double quantity,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate movementDate,
        Double unitCost, Double totalCost, double charges, String notes, boolean voided, LocalDateTime createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate allotmentOrTransferDate,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate previousOwnerAcquisitionDate,
        String counterpartyHolderId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate acquisitionDate,
        AcquisitionDateBound acquisitionDateBound, AcquisitionMode acquisitionMode, OpeningSource openingSource,
        PreviousOwnerAcquisition previousOwnerAcquisition,
        List<String> warnings, LocalDateTime voidedAt, String voidReason,
        @With List<PendingTradeResponse> released) {

    public SecurityMovementResponse {
        released = List.copyOf(released);
    }

    public static SecurityMovementResponse from(SecurityMovementEntity row) {
        return from(row, List.of());
    }

    public static SecurityMovementResponse from(SecurityMovementEntity row, List<String> warnings) {
        return new SecurityMovementResponse(row.getId(), row.getAccountHolderId(), row.getBrokerName(), row.getAssetType(),
                row.getStockCode(), row.getStockName(), row.getIsin(), row.getDirection(), row.getReasonCode(),
                row.getReasonCode().depositoryCode().orElse(null), row.getQuantity(), row.getMovementDate(), row.getUnitCost(),
                row.getTotalCost(), row.getCharges(), row.getNotes(), row.isVoided(), row.getAuditMetadata().getCreatedAt(),
                row.getAllotmentOrTransferDate(), row.getPreviousOwnerAcquisitionDate(), row.getCounterpartyHolderId(),
                row.getAcquisitionDate(), row.getAcquisitionDateBound(), row.getAcquisitionMode(), row.getOpeningSource(),
                row.getPreviousOwnerAcquisition(), warnings, row.getVoidedAt(), row.getVoidReason(), List.of());
    }
}
