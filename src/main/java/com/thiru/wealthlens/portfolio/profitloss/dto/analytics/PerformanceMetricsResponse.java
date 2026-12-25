package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PerformanceMetricsResponse {
    private Long totalTrades;
    private Long winCount;
    private Long lossCount;
    private Long breakevenCount;
    private Double averageProfitPerWin;
    private Double averageLossPerLoss;
    private Double winLossRatio;
    private Double averageHoldingPeriodDays;
    private Double portfolioTurnover;
    private StockPerformance bestPerformingStock;
    private StockPerformance worstPerformingStock;
    /** Stocks left out because what some of the sold shares cost is not known (W-709). */
    private List<String> stocksWithoutProfit;
}
