package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import java.time.LocalDateTime;

/** One trade correction as recorded (W-540k K2); never an entity. */
public record TradeAmendmentResponse(String id, String transactionId, AmendmentKind kind, String before, String after,
        String reason, LocalDateTime at) {

    public static TradeAmendmentResponse from(TradeAmendmentEntity row) {
        return new TradeAmendmentResponse(row.getId(), row.getTransactionId(), row.getKind(), row.getBeforeJson(),
                row.getAfterJson(), row.getReason(), row.getAuditMetadata().getCreatedAt());
    }
}
