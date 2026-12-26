package com.thiru.wealthlens.portfolio.calculator.dto;

import java.math.BigDecimal;
import java.util.List;

/** A projection at the actual starting contribution, including any rounding up to reach a goal. */
public record SIPResponse(BigDecimal initialAmount, BigDecimal invested, BigDecimal growth, BigDecimal futureValue,
        List<Year> years) {
    public SIPResponse {
        years = List.copyOf(years);
    }

    /** Cumulative amounts at each anniversary and at the end of a partial year. */
    public record Year(int month, BigDecimal invested, BigDecimal growth, BigDecimal futureValue) {
    }
}
