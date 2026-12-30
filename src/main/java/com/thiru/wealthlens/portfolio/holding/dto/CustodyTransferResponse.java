package com.thiru.wealthlens.portfolio.holding.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.With;

/** One custody transfer as recorded (W-525a), with its source-to-destination lot links; never an entity. {@code accountHolderName} is the name its holder goes by now (W-929). */
public record CustodyTransferResponse(
        String id,
        String accountHolderId,
        BrokerName fromBroker,
        BrokerName toBroker,
        AssetType assetType,
        String stockCode,
        String stockName,
        String isin,
        double quantity,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate transferDate,
        double dpCharge,
        String notes,
        boolean voided,
        LocalDateTime createdAt,
        List<CustodyTransferLotResponse> lots,
        LocalDateTime voidedAt,
        String voidReason,
        @With List<PendingTradeResponse> released,
        @With String accountHolderName) {

    public CustodyTransferResponse {
        released = List.copyOf(released);
    }

    /** One moved lot link, with the copied cost and charge facts. */
    public record CustodyTransferLotResponse(
            String id,
            String sourceLotId,
            String destinationLotId,
            double movedQuantity,
            @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate originalAcquisitionDate,
            double unitCost,
            double allocatedBrokerCharges,
            double allocatedMiscCharges,
            Map<String, Double> buyChargeBreakup,
            AcquisitionMode acquisitionMode) {
    }

    public static CustodyTransferResponse from(CustodyTransferEntity row, List<CustodyTransferLotEntity> lotRows) {
        List<CustodyTransferLotResponse> lots = lotRows.stream()
                .map(lot -> new CustodyTransferLotResponse(lot.getId(), lot.getSourceLotId(), lot.getDestinationLotId(),
                        lot.getMovedQuantity(), lot.getOriginalAcquisitionDate(), lot.getUnitCost(),
                        lot.getAllocatedBrokerCharges(), lot.getAllocatedMiscCharges(),
                        lot.getBuyChargeBreakup() == null ? null : new LinkedHashMap<>(lot.getBuyChargeBreakup()),
                        lot.getAcquisitionMode()))
                .toList();
        return new CustodyTransferResponse(row.getId(), row.getAccountHolderId(), row.getFromBroker(), row.getToBroker(),
                row.getAssetType(), row.getStockCode(), row.getStockName(), row.getIsin(), row.getQuantity(),
                row.getTransferDate(), row.getDpCharge(), row.getNotes(), row.isVoided(),
                row.getAuditMetadata() == null ? null : row.getAuditMetadata().getCreatedAt(), lots,
                row.getVoidedAt(), row.getVoidReason(), List.of(), null);
    }
}
