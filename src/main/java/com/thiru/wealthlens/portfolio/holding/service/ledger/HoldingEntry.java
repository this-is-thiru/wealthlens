package com.thiru.wealthlens.portfolio.holding.service.ledger;

import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.Optional;

/**
 * One recorded event that brought shares into a holding or took them out (W-540q11). Sealed, and switched on without a default, so
 * a new kind does not compile until every reader says what it means.
 */
public sealed interface HoldingEntry {

    HoldingEntryKind kind();

    String id();

    LocalDate date();

    String stockCode();

    String stockName();

    String accountHolderId();

    /** What the entry adds to {@code key}'s quantity, negative when it takes away, zero when it does not touch the key. */
    double quantityChange(HoldingKey key);

    Cash cash();

    /** What the owner paid or received for an entry, as far as it is recorded. */
    sealed interface Cash {

        /** Rupees received, negative when paid. */
        record Flow(double amountRupees) implements Cash {
        }

        /** The entry moves no money: a split of a recorded cost, or a move between the owner's own accounts. */
        record None() implements Cash {
        }

        /** Shares came or went and what was paid for them is not known. */
        record NotRecorded() implements Cash {
        }
    }

    /** @param charge what the engine recorded for the trade, empty when it has no row */
    record Trade(TransactionEntity row, Optional<UserChargeEntity> charge) implements HoldingEntry {

        @Override
        public HoldingEntryKind kind() {
            return HoldingEntryKind.TRADE;
        }

        @Override
        public String id() {
            return row.getId();
        }

        @Override
        public LocalDate date() {
            return row.getTransactionDate();
        }

        @Override
        public String stockCode() {
            return row.getStockCode();
        }

        @Override
        public String stockName() {
            return row.getStockName();
        }

        @Override
        public String accountHolderId() {
            return row.getAccountHolderId();
        }

        @Override
        public double quantityChange(HoldingKey key) {
            // A squared-off trade never reached the holding
            if (row.getTradeNature() == TradeNature.INTRADAY || row.getQuantity() == null || !HoldingKey.of(row).equals(key)) {
                return 0;
            }
            return row.getTransactionType() == TransactionType.BUY ? row.getQuantity() : -row.getQuantity();
        }

        /** The engine's figure where it stands behind one, else the charge entered with the trade (W-478). */
        public double charges() {
            return charge.filter(UserChargeEntity::hasFigure).map(UserChargeEntity::getTotalCharges).orElse(row.getBrokerCharges())
                    + row.getMiscCharges();
        }

        @Override
        public Cash cash() {
            CorporateActionType action = row.getCorporateActionType();
            if (action == CorporateActionType.BONUS || action == CorporateActionType.DEMERGER
                    || (action != null && CorporateActionType.CONVERSION_ACTIONS.contains(action))) {
                // It splits or moves an already recorded buy's cost, or is free; it is not a new outflow (W-476, W-573)
                return new Cash.None();
            }
            double gross = row.getPrice() * row.getQuantity();
            return switch (row.getTransactionType()) {
                case BUY -> new Cash.Flow(-(gross + charges()));
                case SELL -> new Cash.Flow(gross - charges());
            };
        }
    }

    record Movement(SecurityMovementEntity row) implements HoldingEntry {

        @Override
        public HoldingEntryKind kind() {
            return HoldingEntryKind.MOVEMENT;
        }

        @Override
        public String id() {
            return row.getId();
        }

        @Override
        public LocalDate date() {
            return row.getMovementDate();
        }

        @Override
        public String stockCode() {
            return row.getStockCode();
        }

        @Override
        public String stockName() {
            return row.getStockName();
        }

        @Override
        public String accountHolderId() {
            return row.getAccountHolderId();
        }

        @Override
        public double quantityChange(HoldingKey key) {
            if (!HoldingKey.of(row).equals(key)) {
                return 0;
            }
            return row.getDirection() == MovementDirection.CREDIT ? row.getQuantity() : -row.getQuantity();
        }

        @Override
        public Cash cash() {
            return switch (row.getReasonCode()) {
                case IPO_CREDIT -> row.statedUnitCost()
                        .<Cash>map(unitCost -> new Cash.Flow(-(unitCost * row.getQuantity() + row.getCharges())))
                        .orElseGet(Cash.NotRecorded::new);
                case OWN_ACCOUNT_TRANSFER -> new Cash.None();
                // An ESOP's stated cost is its market value on exercise, an opening's or a gift's is a cost basis: none is what was paid
                case ESOP_CREDIT, GIFT, FAMILY_TRANSFER, OPENING_POSITION -> new Cash.NotRecorded();
            };
        }
    }

    record Transfer(CustodyTransferEntity row) implements HoldingEntry {

        @Override
        public HoldingEntryKind kind() {
            return HoldingEntryKind.TRANSFER;
        }

        @Override
        public String id() {
            return row.getId();
        }

        @Override
        public LocalDate date() {
            return row.getTransferDate();
        }

        @Override
        public String stockCode() {
            return row.getStockCode();
        }

        @Override
        public String stockName() {
            return row.getStockName();
        }

        @Override
        public String accountHolderId() {
            return row.getAccountHolderId();
        }

        @Override
        public double quantityChange(HoldingKey key) {
            if (key.equals(new HoldingKey(row.getEmail(), row.getStockCode(), row.getToBroker(), row.getAccountHolderId()))) {
                return row.getQuantity();
            }
            return key.equals(new HoldingKey(row.getEmail(), row.getStockCode(), row.getFromBroker(), row.getAccountHolderId()))
                    ? -row.getQuantity() : 0;
        }

        @Override
        public Cash cash() {
            return new Cash.None();
        }
    }
}
