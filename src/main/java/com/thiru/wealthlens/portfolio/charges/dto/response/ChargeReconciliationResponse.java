package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.enums.NotComparedReason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.List;

/**
 * What the engine worked out against what was entered, trade by trade.
 *
 * @param notEnteredCount the priced trades with no charge entered, which no total counts (W-872)
 */
public record ChargeReconciliationResponse(
        List<Row> rows,
        double totalComputed,
        double totalEntered,
        double totalDelta,
        int comparableCount,
        int unresolvedCount,
        int notEnteredCount,
        int transactionsWithoutComputation) {

    /**
     * @param stockName the stock's name on file, null when it has none (W-874)
     * @param entered the charge entered, null when none was: a file that brings no charge, or a trade no longer on file
     * @param notComparedReason the {@code note} as a code (W-921); null where the two figures are compared
     */
    public record Row(
            String transactionId,
            String stockCode,
            String stockName,
            LocalDate transactionDate,
            BrokerName brokerName,
            AssetType assetType,
            ChargeEvent event,
            ChargeResolution resolution,
            String scheduleCode,
            double computed,
            Double entered,
            Double delta,
            boolean comparable,
            String note,
            NotComparedReason notComparedReason) {}
}
