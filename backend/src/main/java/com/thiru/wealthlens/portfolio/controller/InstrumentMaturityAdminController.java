package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.InstrumentMaturityListRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentMaturityResponse;
import com.thiru.wealthlens.portfolio.dto.MaturityRegistration;
import com.thiru.wealthlens.portfolio.service.InstrumentMaturityService;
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

/** The day each instrument matures, kept by the owner (W-540q12, D-1628); never seeded. Runbook §1.79 gives the call and its checks. */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/instrument-maturities")
@RestController
public class InstrumentMaturityAdminController {

    private final InstrumentMaturityService instrumentMaturityService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping
    public MaturityRegistration register(@Valid @RequestBody InstrumentMaturityListRequest request) {
        return instrumentMaturityService.register(request.maturities());
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping
    public PagedModel<InstrumentMaturityResponse> maturities(Pageable pageable) {
        return new PagedModel<>(instrumentMaturityService.maturities(pageable));
    }
}
