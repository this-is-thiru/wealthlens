package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What a holding is replayed from: its recorded trades in the order they were made (trade date, then arrival, then id), the
 * charge the engine recorded for each, which the replay reads instead of pricing the trade again, the corporate actions performed
 * on the holding, by ex-date (W-540e1), its security movements that are not trades (W-540h1), by credit date, and its
 * non-voided custody transfers touching the key (W-525b).
 *
 * @param trades the key's trades, processed or stored before statuses were written, in trade order
 * @param chargesByTransactionId the recorded charge of each trade that has one
 * @param actions the actions performed on the holding, ordered by ex-date, record date, priority and id
 * @param movements the key's live security movements, replayed beside the trades
 * @param blockingGaps the gaps that restrict FIFO, by holding key
 * @param custodyTransfers the custody transfers touching the key, each with its moved lots and direction
 */
public record HoldingEntries(List<TransactionEntity> trades, Map<String, UserChargeEntity> chargesByTransactionId,
        List<ReplayedAction> actions, List<SecurityMovementEntity> movements,
        List<CustodyTransferEntry> custodyTransfers, Map<HoldingKey, List<Range>> blockingGaps) {

    private static final Comparator<ReplayedAction> EX_DATE_ORDER = Comparator
            .comparing((ReplayedAction performed) -> performed.action().getExDate())
            .thenComparing(performed -> performed.action().getRecordDate(), Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingInt(performed -> performed.action().getPriority())
            .thenComparing(performed -> performed.action().getId());

    /** The entries of a holding that has no movement, so a replay of trades alone names none. */
    public HoldingEntries(List<TransactionEntity> trades, Map<String, UserChargeEntity> chargesByTransactionId,
            List<ReplayedAction> actions) {
        this(trades, chargesByTransactionId, actions, List.of(), List.of());
    }

    public HoldingEntries(List<TransactionEntity> trades, Map<String, UserChargeEntity> chargesByTransactionId,
            List<ReplayedAction> actions, List<SecurityMovementEntity> movements, List<CustodyTransferEntry> custodyTransfers) {
        this(trades, chargesByTransactionId, actions, movements, custodyTransfers, Map.of());
    }

    public HoldingEntries {
        trades = List.copyOf(trades);
        chargesByTransactionId = Map.copyOf(chargesByTransactionId);
        actions = actions.stream().sorted(EX_DATE_ORDER).toList();
        movements = List.copyOf(movements);
        custodyTransfers = List.copyOf(custodyTransfers);
        blockingGaps = Map.copyOf(blockingGaps);
    }

    /** One custody transfer touching a holding key, with its moved lots and whether this key is the sender. */
    public record CustodyTransferEntry(CustodyTransferEntity transfer, List<CustodyTransferLotEntity> lots,
                                       boolean outgoing) {

        public CustodyTransferEntry {
            lots = List.copyOf(lots);
        }
    }

    public Optional<UserChargeEntity> chargeOf(String transactionId) {
        return Optional.ofNullable(chargesByTransactionId.get(transactionId));
    }

    /** The trade's computation as the engine handed it to the trade path, rebuilt from the row that recorded it. */
    public Optional<ChargeComputation> computationOf(String transactionId) {
        return chargeOf(transactionId).map(charge -> new ChargeComputation(charge.getScheduleId(), charge.getScheduleCode(),
                charge.getStatutoryScheduleId(), charge.getStatutoryScheduleCode(), charge.getInstrumentId(),
                charge.getResolution(), List.copyOf(charge.getLines()), charge.getTotalCharges()));
    }
}
