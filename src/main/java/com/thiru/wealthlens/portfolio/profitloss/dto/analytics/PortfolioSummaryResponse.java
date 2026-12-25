package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import java.time.LocalDateTime;
import java.util.List;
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
    private LocalDateTime lastUpdated;
}
