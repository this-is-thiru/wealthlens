package com.thiru.wealthlens.portfolio.instrument.controller;

import com.thiru.wealthlens.portfolio.instrument.dto.FundSharesRegistration;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesListRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesResponse;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Each fund's holdings shares per tax year, kept by the owner from its factsheet (W-437a, D-1073); never seeded. Runbook §1.5
 * gives the call and its checks.
 */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/instrument-fund-shares")
@RestController
public class InstrumentFundSharesAdminController {

    private final InstrumentFundSharesService instrumentFundSharesService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping
    public FundSharesRegistration register(@Valid @RequestBody InstrumentFundSharesListRequest request) {
        return instrumentFundSharesService.register(request.funds());
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping
    public PagedModel<InstrumentFundSharesResponse> funds(Pageable pageable) {
        return new PagedModel<>(instrumentFundSharesService.funds(pageable));
    }
}
