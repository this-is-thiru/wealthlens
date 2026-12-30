package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import java.time.LocalDate;
import java.util.List;

/**
 * Response for {@code GET /api/v1/me/portfolio/covered-periods}: covered islands, all uncovered gaps, and each blocking
 * gap with the held sales it keeps back (W-586g g1, D-1468).
 */
public record CoverageTimelineAnswer(List<Range> islands, List<Range> gaps, List<BlockingGap> blockingGaps) {

    public CoverageTimelineAnswer {
        islands = List.copyOf(islands);
        gaps = List.copyOf(gaps);
        blockingGaps = List.copyOf(blockingGaps);
    }

    public record BlockingGap(LocalDate coversFrom, LocalDate coversTo, List<HeldSale> heldSales) {

        public BlockingGap {
            heldSales = List.copyOf(heldSales);
        }
    }

    /** @param stockName the stock's name on file (W-928); null while it has none */
    public record HeldSale(String pendingTradeId, String stockCode, LocalDate saleDate, double quantity, String stockName) {
    }
}
