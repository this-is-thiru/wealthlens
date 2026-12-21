package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.BusinessTrustRegistration;
import com.thiru.wealthlens.portfolio.dto.InstrumentBusinessTrustListRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentBusinessTrustResponse;
import com.thiru.wealthlens.portfolio.service.InstrumentBusinessTrustService;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Each business-trust unit's registered kind (REIT or InvIT), kept by the owner (W-600, D-1501); never seeded. Runbook §1.67
 * gives the calls and checks.
 */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/instrument-business-trusts")
@RestController
public class InstrumentBusinessTrustAdminController {

    private final InstrumentBusinessTrustService instrumentBusinessTrustService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping
    public BusinessTrustRegistration register(@Valid @RequestBody InstrumentBusinessTrustListRequest request) {
        return instrumentBusinessTrustService.register(request.trusts());
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping
    public PagedModel<InstrumentBusinessTrustResponse> trusts(Pageable pageable) {
        return new PagedModel<>(instrumentBusinessTrustService.trusts(pageable));
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @DeleteMapping("/{stockCode}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable String stockCode) {
        instrumentBusinessTrustService.remove(stockCode);
    }
}
