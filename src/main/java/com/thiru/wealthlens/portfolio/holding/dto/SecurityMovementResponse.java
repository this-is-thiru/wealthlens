package com.thiru.wealthlens.portfolio.holding.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.GiftRelationship;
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
import java.util.Map;
import lombok.With;

/**
 * One security movement as recorded (W-540h1); never an entity.
 *
 * @param accountHolderName the name the account holder goes by now (W-929)
 * @param counterpartyHolderName the same for the other person of a gift between two holders; null for every other movement
 */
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
        PreviousOwnerAcquisition previousOwnerAcquisition, GiftRelationship receiverRelationship,
        List<String> warnings, LocalDateTime voidedAt, String voidReason,
        @With List<PendingTradeResponse> released, @With String accountHolderName, @With String counterpartyHolderName) {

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
                row.getPreviousOwnerAcquisition(), row.getReceiverRelationship(), warnings, row.getVoidedAt(), row.getVoidReason(), List.of(), null, null);
    }

    /** The same movement with the names of its people, read by id; an id not among them stays without a name. */
    public SecurityMovementResponse named(Map<String, String> holders) {
        return withAccountHolderName(holders.get(accountHolderId))
                .withCounterpartyHolderName(counterpartyHolderId == null ? null : holders.get(counterpartyHolderId));
    }
}
