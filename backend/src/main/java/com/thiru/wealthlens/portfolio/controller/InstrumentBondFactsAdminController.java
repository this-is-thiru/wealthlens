package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.BondFactsRegistration;
import com.thiru.wealthlens.portfolio.dto.InstrumentBondFactsListRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentBondFactsResponse;
import com.thiru.wealthlens.portfolio.service.InstrumentBondFactsService;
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
 * Each bond or debenture's facts — listed, market-linked — kept by the owner (W-437c, D-1088); never seeded. Runbook §1.11 gives
 * the call and its checks.
 */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/instrument-bond-facts")
@RestController
public class InstrumentBondFactsAdminController {

    private final InstrumentBondFactsService instrumentBondFactsService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping
    public BondFactsRegistration register(@Valid @RequestBody InstrumentBondFactsListRequest request) {
        return instrumentBondFactsService.register(request.bonds());
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping
    public PagedModel<InstrumentBondFactsResponse> bonds(Pageable pageable) {
        return new PagedModel<>(instrumentBondFactsService.bonds(pageable));
    }
}
