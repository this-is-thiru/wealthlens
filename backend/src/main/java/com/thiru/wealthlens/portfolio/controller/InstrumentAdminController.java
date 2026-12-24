package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentResponse;
import com.thiru.wealthlens.portfolio.service.InstrumentService;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The instruments and what each one is, confirmed by the owner (W-650b, D-1631), since every account reads the same rows. */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/instruments")
@RestController
public class InstrumentAdminController {

    private final InstrumentService instrumentService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping
    public PagedModel<InstrumentResponse> instruments(Pageable pageable) {
        return new PagedModel<>(instrumentService.instruments(pageable));
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PutMapping("/{stockCode}/confirmation")
    public InstrumentResponse confirm(@PathVariable String stockCode, @Valid @RequestBody InstrumentConfirmationRequest request) {
        return instrumentService.confirm(stockCode, request);
    }
}
