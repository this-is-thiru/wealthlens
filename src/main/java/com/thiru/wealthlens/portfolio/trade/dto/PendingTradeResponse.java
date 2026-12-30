package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * A trade in {@code portfolio.pending_trades} as shown to the owner (W-540b2, R2 – R5; no @JsonFormat on dates per W-403).
 *
 * @param heldQuantity the shares held when the sale was found short of them; null for a trade waiting for another reason, and for one
 *     held before these were kept, until it is checked again (W-737)
 * @param missingFrom the first day of the dates no file covers, whose trades may be the shares missing; null when no dates are missing
 * @param missingTo the last day of those dates
 * @param instrumentKind what the stock is, as on file now; null while it is not on file, or its kind is not (W-913)
 */
public record PendingTradeResponse(
        String id,
        PendingTradeStatus status,
        PendingReasonCode reasonCode,
        String reason,
        String resemblesId,
        String groupId,
        HeldTradeSource source,
        String fileName,
        Integer fileRow,
        String stockCode,
        String stockName,
        AssetType assetType,
        BrokerName brokerName,
        String accountHolderId,
        String accountHolder,
        TransactionType transactionType,
        LocalDate transactionDate,
        double quantity,
        double price,
        PendingTradeResolution resolution,
        String resolvedBy,
        LocalDateTime resolvedAt,
        String resolutionNote,
        Double heldQuantity,
        LocalDate missingFrom,
        LocalDate missingTo,
        InstrumentKind instrumentKind) {

    public static PendingTradeResponse from(PendingTradeEntity row, Map<String, String> holderNames,
            Map<String, InstrumentKind> kinds) {
        return new PendingTradeResponse(
                row.getId(), row.getStatus(), row.getReasonCode(), row.getReason(), row.getResemblesId(), row.getGroupId(),
                row.getSource(), row.getFileName(), row.getFileRow(), row.getStockCode(), row.getStockName(), row.getAssetType(),
                row.getBrokerName(), row.getAccountHolderId(), holderNames.get(row.getAccountHolderId()),
                row.getTransactionType(), row.getTransactionDate(), row.getQuantity(), row.getPrice(),
                row.getResolution(), row.getResolvedBy(), row.getResolvedAt(), row.getResolutionNote(),
                row.getHeldQuantity(), row.getMissingFrom(), row.getMissingTo(), kinds.get(row.getStockCode()));
    }
}
