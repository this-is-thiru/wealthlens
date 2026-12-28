package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PortfolioSummaryResponse {
    private Double totalInvested;
    private Double currentPortfolioValue;
    private Double totalRealizedProfit;
    private Double totalUnrealizedProfit;
    private Double overallReturnPercentage;
    private Long totalTrades;
    private Long buyTrades;
    private Long sellTrades;
    /** Allotments, employee shares, gifts and openings: shares that arrived without a trade (W-540q11). */
    private Long movementCredits;
    private Long holdingCount;
    @Builder.Default
    private List<String> unknownCostStocks = List.of();
    /** The names on file of {@code unknownCostStocks}, by stock code; one with no name is absent (W-845). */
    @Builder.Default
    private Map<String, String> stockNames = Map.of();
    private LocalDateTime lastUpdated;
}
