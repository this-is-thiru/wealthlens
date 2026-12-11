package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What a holding is replayed from: its recorded trades in the order they were made (trade date, then arrival, then id), and the
 * charge the engine recorded for each, which the replay reads instead of pricing the trade again.
 *
 * @param trades the key's trades, processed or stored before statuses were written, in trade order
 * @param chargesByTransactionId the recorded charge of each trade that has one
 */
public record HoldingEntries(List<TransactionEntity> trades, Map<String, UserChargeEntity> chargesByTransactionId) {

    public HoldingEntries {
        trades = List.copyOf(trades);
        chargesByTransactionId = Map.copyOf(chargesByTransactionId);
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
