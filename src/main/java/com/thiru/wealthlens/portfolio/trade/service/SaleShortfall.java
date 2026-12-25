package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import java.time.LocalDate;
import java.util.Optional;

/** The quantities at a delivery sale that the available lots cannot cover. */
public record SaleShortfall(LocalDate date, double held, double sold, Optional<Range> gap) {

    public String heldReason() {
        return wholeOrDecimal(held) + " held on " + date + ", " + wholeOrDecimal(sold) + " sold"
                + gap.map(range -> "; lots before the uncovered gap " + range.coversFrom() + " – "
                        + range.coversTo() + " are not counted").orElse("");
    }

    public static String wholeOrDecimal(double quantity) {
        return quantity == Math.rint(quantity) ? String.valueOf((long) quantity) : String.valueOf(quantity);
    }
}
