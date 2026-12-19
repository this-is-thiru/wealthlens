package com.thiru.wealthlens.portfolio.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;

/** One sale row whose lot cost is unknown, listed beside P&amp;L figures so the caller sees what was left out (W-586c). */
public record UnknownCostSale(
        String id,
        String stockCode,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate sellDate,
        double quantity,
        double saleValue) {
}
