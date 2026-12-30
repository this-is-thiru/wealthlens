package com.thiru.wealthlens.portfolio.holding.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CashRecord;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;
import java.util.Optional;
import lombok.With;

/**
 * One entry of a holding's history (W-540q11): a trade, a security movement or a custody transfer, told apart by {@code kind}.
 *
 * @param brokerName the broker of a trade or movement; a transfer names {@code fromBroker} and {@code toBroker} instead
 * @param direction whether shares came or went; absent for a transfer, which does both
 * @param price the trade's price, or the unit cost stated for a movement
 * @param instrumentKind what the stock is, as on file now (W-913); absent while its kind is not on file, and from the workbook, which has no such column
 * @param accountHolderName the name the account holder goes by now (W-929); absent from the workbook, which has no such column
 * @param cashFlowRupees received, or negative when paid; present only when {@code cashRecord} is {@code RECORDED}
 */
public record HoldingEntryResponse(HoldingEntryKind kind, String id,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate date,
        String stockCode, String stockName, AssetType assetType, String accountHolderId, BrokerName brokerName,
        BrokerName fromBroker, BrokerName toBroker, MovementDirection direction, MovementReasonCode reasonCode,
        CorporateActionType corporateActionType, TradeNature tradeNature, Double quantity, Double price, Double charges,
        CashRecord cashRecord, Double cashFlowRupees, Optional<InstrumentKind> instrumentKind,
        @With String accountHolderName) {

    public static HoldingEntryResponse from(HoldingEntry entry, Optional<InstrumentKind> instrumentKind) {
        CashRecord cashRecord = switch (entry.cash()) {
            case HoldingEntry.Cash.Flow _ -> CashRecord.RECORDED;
            case HoldingEntry.Cash.None _ -> CashRecord.NONE;
            case HoldingEntry.Cash.NotRecorded _ -> CashRecord.NOT_RECORDED;
        };
        Double cashFlow = entry.cash() instanceof HoldingEntry.Cash.Flow(double amountRupees) ? amountRupees : null;
        return switch (entry) {
            case HoldingEntry.Trade trade -> ofTrade(trade, cashRecord, cashFlow, instrumentKind);
            case HoldingEntry.Movement movement -> ofMovement(movement.row(), cashRecord, cashFlow, instrumentKind);
            case HoldingEntry.Transfer transfer -> ofTransfer(transfer.row(), cashRecord, cashFlow, instrumentKind);
        };
    }

    private static HoldingEntryResponse ofTrade(HoldingEntry.Trade trade, CashRecord cashRecord, Double cashFlow,
            Optional<InstrumentKind> instrumentKind) {
        TransactionEntity row = trade.row();
        MovementDirection direction = row.getTransactionType() == TransactionType.BUY ? MovementDirection.CREDIT : MovementDirection.DEBIT;
        return new HoldingEntryResponse(trade.kind(), row.getId(), row.getTransactionDate(), row.getStockCode(), row.getStockName(),
                row.getAssetType(), row.getAccountHolderId(), row.getBrokerName(), null, null, direction, null,
                row.getCorporateActionType(), row.getTradeNature(), row.getQuantity(), row.getPrice(), trade.charges(),
                cashRecord, cashFlow, instrumentKind, null);
    }

    private static HoldingEntryResponse ofMovement(SecurityMovementEntity row, CashRecord cashRecord, Double cashFlow,
            Optional<InstrumentKind> instrumentKind) {
        return new HoldingEntryResponse(HoldingEntryKind.MOVEMENT, row.getId(), row.getMovementDate(), row.getStockCode(),
                row.getStockName(), row.getAssetType(), row.getAccountHolderId(), row.getBrokerName(), null, null,
                row.getDirection(), row.getReasonCode(), null, null, row.getQuantity(), row.statedUnitCost().orElse(null),
                row.getCharges(), cashRecord, cashFlow, instrumentKind, null);
    }

    private static HoldingEntryResponse ofTransfer(CustodyTransferEntity row, CashRecord cashRecord, Double cashFlow,
            Optional<InstrumentKind> instrumentKind) {
        return new HoldingEntryResponse(HoldingEntryKind.TRANSFER, row.getId(), row.getTransferDate(), row.getStockCode(),
                row.getStockName(), row.getAssetType(), row.getAccountHolderId(), null, row.getFromBroker(), row.getToBroker(),
                null, null, null, null, row.getQuantity(), null, row.getDpCharge(), cashRecord, cashFlow, instrumentKind, null);
    }
}
