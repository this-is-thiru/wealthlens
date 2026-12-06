package com.thiru.wealthlens.portfolio.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.HeldTradeEntity;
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
}
