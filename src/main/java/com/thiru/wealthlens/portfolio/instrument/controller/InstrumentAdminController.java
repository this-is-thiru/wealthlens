package com.thiru.wealthlens.portfolio.instrument.controller;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationsRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentProposals;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentResponse;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentConfirmationService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentProposalService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The instruments and what each one is, confirmed by the owner (W-650b, D-1631), since every account reads the same rows. */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/instruments")
@RestController
public class InstrumentAdminController {

    private final InstrumentService instrumentService;
    private final InstrumentProposalService instrumentProposalService;
    private final InstrumentConfirmationService instrumentConfirmationService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping
    public PagedModel<InstrumentResponse> instruments(@RequestParam Optional<String> search,
            @RequestParam(defaultValue = "") List<String> stockCodes, @RequestParam(defaultValue = "false") boolean unconfirmedOnly, Pageable pageable) {
        return new PagedModel<>(instrumentService.instruments(search, stockCodes, unconfirmedOnly, pageable));
    }

    /** What NSE's, BSE's and AMFI's files say of the instruments on file; nothing is stored. */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/proposals")
    public InstrumentProposals propose(@RequestParam("files") List<MultipartFile> files) {
        return instrumentProposalService.propose(files);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/confirmations")
    public List<InstrumentResponse> confirm(@Valid @RequestBody InstrumentConfirmationsRequest request) {
        return instrumentConfirmationService.confirm(request.instruments());
    }
}
