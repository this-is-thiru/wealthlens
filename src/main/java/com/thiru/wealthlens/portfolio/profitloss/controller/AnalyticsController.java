package com.thiru.wealthlens.portfolio.profitloss.controller;

import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.AssetAllocationResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.PerformanceMetricsResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.PortfolioSummaryResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.UnderlyingAllocation;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrRequest;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrResponse;
import com.thiru.wealthlens.portfolio.profitloss.service.AnalyticsService;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.TradeActivityResponse;
import com.thiru.wealthlens.portfolio.trade.service.TradeActivityService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@MeApi
@RequestMapping("/analytics")
@RestController
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;
    private final TradeActivityService tradeActivityService;

    @GetMapping("/portfolio-summary")
    public ResponseEntity<PortfolioSummaryResponse> getPortfolioSummary(@CallerEmail String email,
            @RequestParam(required = false) Optional<String> accountHolderId) {
        return ResponseEntity.ok(analyticsService.getPortfolioSummary(UserMail.from(email), accountHolderId));
    }

    @GetMapping("/asset-allocation")
    public ResponseEntity<List<AssetAllocationResponse>> getAssetAllocation(@CallerEmail String email,
            @RequestParam(defaultValue = "false") boolean splitByKind,
            @RequestParam(required = false) Optional<String> accountHolderId) {
        return ResponseEntity.ok(analyticsService.getAssetAllocation(UserMail.from(email), accountHolderId, splitByKind));
    }

    @GetMapping("/allocation-by-underlying")
    public List<UnderlyingAllocation> allocationByUnderlying(@CallerEmail String email,
            @RequestParam(required = false) Optional<String> accountHolderId) {
        return analyticsService.allocationByUnderlying(UserMail.from(email), accountHolderId);
    }

    @GetMapping("/performance-metrics")
    public ResponseEntity<PerformanceMetricsResponse> getPerformanceMetrics(@CallerEmail String email,
            @RequestParam(required = false) Optional<String> accountHolderId) {
        return ResponseEntity.ok(analyticsService.getPerformanceMetrics(UserMail.from(email), accountHolderId));
    }

    /** The totals of the user's trades between two dates, both included, or of all of them (W-649). */
    @GetMapping("/trade-activity")
    public TradeActivityResponse getTradeActivity(@CallerEmail String email,
            @RequestParam(required = false) Optional<String> accountHolderId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate to) {
        return tradeActivityService.activity(UserMail.from(email), accountHolderId, from, to);
    }

    @PostMapping("/xirr")
    public ResponseEntity<XirrResponse> calculateXirr(@CallerEmail String email,
            @RequestParam(required = false) Optional<String> accountHolderId, @Valid @RequestBody XirrRequest request) {
        return ResponseEntity.ok(analyticsService.calculateXirr(UserMail.from(email), accountHolderId, request));
    }
}
