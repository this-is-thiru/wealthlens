package com.thiru.wealthlens.portfolio.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.HeldTradeEntity;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import java.time.LocalDate;
import java.util.Map;

/** A held trade as the owner answers it (W-440e1, W-440e2; D-1063 C16). */
public record HeldTradeResponse(String id, HeldTradeStatus status, HeldTradeSource source, String reason, String resemblesId,
        String fileName, Integer fileRow,
        String stockCode, String stockName, BrokerName brokerName, String accountHolderId, String accountHolder,
        TransactionType transactionType,
        @JsonFormat(pattern = "yyyy-MM-dd") LocalDate transactionDate, double quantity, double price) {

    /** The held trade, its holder named by {@code holderNames} (id to name, {@code AccountHolders.names}; W-502b). */
    public static HeldTradeResponse from(HeldTradeEntity held, Map<String, String> holderNames) {
        return new HeldTradeResponse(held.getId(), held.getStatus(), held.getSource(), held.getReason(), held.getResemblesId(), held.getFileName(),
                held.getFileRow(), held.getStockCode(), held.getStockName(), held.getBrokerName(), held.getAccountHolderId(), holderNames.get(held.getAccountHolderId()),
                held.getTransactionType(), held.getTransactionDate(), held.getQuantity(), held.getPrice());
    }

    /** A pending trade projected to the legacy held-trade shape (W-540b1; removed in W-540m). */
    public static HeldTradeResponse from(PendingTradeEntity pending, Map<String, String> holderNames) {
        HeldTradeStatus legacyStatus = pending.getStatus() == PendingTradeStatus.SAME_TRADE
                ? HeldTradeStatus.SAME_TRADE
                : pending.getReasonCode() == PendingReasonCode.WAITING_BEHIND ? HeldTradeStatus.WAITING : HeldTradeStatus.HELD;
        return new HeldTradeResponse(pending.getId(), legacyStatus, pending.getSource(), pending.getReason(), pending.getResemblesId(),
                pending.getFileName(), pending.getFileRow(), pending.getStockCode(), pending.getStockName(), pending.getBrokerName(),
                pending.getAccountHolderId(), holderNames.get(pending.getAccountHolderId()), pending.getTransactionType(),
                pending.getTransactionDate(), pending.getQuantity(), pending.getPrice());
    }
}
