package com.thiru.wealthlens.portfolio.instrument.controller;

import com.thiru.wealthlens.portfolio.instrument.dto.StockCodeFold;
import com.thiru.wealthlens.portfolio.instrument.dto.StockCodeFoldRequest;
import com.thiru.wealthlens.portfolio.instrument.service.StockCodeFoldPreview;
import com.thiru.wealthlens.portfolio.instrument.service.StockCodeFoldService;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Corrections to the stock codes trades are stored under, kept by the owner (W-532); runbook §1.40 gives the call and its checks. */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/stock-codes")
@RestController
public class StockCodeAdminController {

    private final StockCodeFoldService stockCodeFoldService;
    private final StockCodeFoldPreview stockCodeFoldPreview;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/{stockCode}/fold")
    public StockCodeFold fold(@PathVariable String stockCode, @Valid @RequestBody StockCodeFoldRequest request) {
        return stockCodeFoldService.fold(stockCode, request);
    }

    /** The counts a fold would answer, or its refusal, with nothing moved (W-755). */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/{stockCode}/fold/preview")
    public StockCodeFold preview(@PathVariable String stockCode, @Valid @RequestBody StockCodeFoldRequest request) {
        return stockCodeFoldPreview.of(stockCode, request);
    }
}
