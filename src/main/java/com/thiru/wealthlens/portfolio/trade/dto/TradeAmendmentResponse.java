package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import java.time.LocalDateTime;

/**
 * One trade correction as recorded (W-540k K2), with the trade it corrected (W-716); never an entity.
 *
 * @param before the fields as stored, a text; {@code fieldsBefore} gives them one by one
 * @param fieldsBefore absent for {@code CHARGES_BY_CODE}, which changes a sale's charges and no field of the trade
 * @param effect what the correction did, in the answer to making it; absent from the list of past ones, which
 *     {@code holding-corrections} answers for
 */
public record TradeAmendmentResponse(String id, String transactionId, AmendmentKind kind, String before, String after,
        String reason, LocalDateTime at, String stockCode, String stockName, BrokerName brokerName, String accountHolderId,
        TransactionType transactionType, TradeFields fieldsBefore, TradeFields fieldsAfter, CorrectionEffect effect) {

    public static TradeAmendmentResponse from(TradeAmendmentEntity row, TransactionEntity trade) {
        return of(row, trade, null);
    }

    public static TradeAmendmentResponse of(TradeAmendmentEntity row, TransactionEntity trade, CorrectionEffect effect) {
        return new TradeAmendmentResponse(row.getId(), row.getTransactionId(), row.getKind(), row.getBeforeJson(),
                row.getAfterJson(), row.getReason(), row.getAuditMetadata().getCreatedAt(), trade.getStockCode(),
                trade.getStockName(), trade.getBrokerName(), trade.getAccountHolderId(), trade.getTransactionType(),
                fields(row, row.getBeforeJson()), fields(row, row.getAfterJson()), effect);
    }

    private static TradeFields fields(TradeAmendmentEntity row, String json) {
        return row.getKind() == AmendmentKind.CHARGES_BY_CODE ? null : TJsonMapper.safeRead(json, TradeFields.class);
    }
}
