package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.util.Comparator;

/**
 * A holding as a depository keeps it: one user's stock at one broker for one account holder (W-540 C3). Lots, sales and
 * corporate actions are replayed per key, since nothing in one key changes another's.
 */
public record HoldingKey(String email, String stockCode, BrokerName brokerName, String accountHolderId) {

    /** By stock, then broker, then holder, so a list of keys reads the same on every run. */
    public static final Comparator<HoldingKey> READING_ORDER = Comparator.comparing(HoldingKey::stockCode,
                    Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(HoldingKey::brokerName, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(HoldingKey::accountHolderId, Comparator.nullsFirst(Comparator.naturalOrder()));

    public static HoldingKey of(TransactionEntity trade) {
        return new HoldingKey(trade.getEmail(), trade.getStockCode(), trade.getBrokerName(), trade.getAccountHolderId());
    }

    public static HoldingKey of(PendingTradeEntity trade) {
        return new HoldingKey(trade.getEmail(), trade.getStockCode(), trade.getBrokerName(), trade.getAccountHolderId());
    }

    public static HoldingKey of(AssetEntity lot) {
        return new HoldingKey(lot.getEmail(), lot.getStockCode(), lot.getBrokerName(), lot.getAccountHolderId());
    }

    public static HoldingKey of(TradeOutcomeEntity row) {
        return new HoldingKey(row.getEmail(), row.getStockCode(), row.getBrokerName(), row.getAccountHolderId());
    }

    public static HoldingKey of(SecurityMovementEntity movement) {
        return new HoldingKey(movement.getEmail(), movement.getStockCode(), movement.getBrokerName(),
                movement.getAccountHolderId());
    }
}
