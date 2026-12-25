package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;

/**
 * One rebuild's change to one holding key, as {@code HoldingRebuild} computed it (W-540d2b): the key, the date its replay
 * covered from, and the quantity and realised gain per financial year before and after. Written by the rebuild inside its own
 * transaction; a type so the writer takes two arguments, not nine.
 *
 * @param accountHolderId the holder whose key changed
 * @param realisedGainBefore realised gain by financial-year label, before the rebuild
 * @param realisedGainAfter the same, after it
 * @param changedSaleYears the years in which a fact of a sale changed, though the year's gain may be the same (W-619)
 */
public record HoldingCorrectionDraft(String accountHolderId, String stockCode, BrokerName brokerName, LocalDate fromDate,
        double quantityBefore, double quantityAfter, Map<String, Double> realisedGainBefore,
        Map<String, Double> realisedGainAfter, Set<String> changedSaleYears) {
}
