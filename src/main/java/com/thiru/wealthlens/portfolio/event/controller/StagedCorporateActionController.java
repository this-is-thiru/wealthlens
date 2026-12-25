package com.thiru.wealthlens.portfolio.event.controller;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.StagedCorporateActionImportResult;
import com.thiru.wealthlens.portfolio.event.dto.StagedCorporateActionRejectRequest;
import com.thiru.wealthlens.portfolio.event.dto.StagedCorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.service.StagedCorporateActionService;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Reviewing staged exchange corporate actions: import, list, promote into a recorded action, or reject (W-540q1, W-540q2). */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/staged")
@RestController
public class StagedCorporateActionController {

    private final StagedCorporateActionService stagedCorporateActionService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/import")
    public StagedCorporateActionImportResult importCsv(@RequestParam("exchange") String exchange,
                                                       @RequestParam("file") MultipartFile file,
                                                       @RequestParam(value = "heldOnly", required = false,
                                                               defaultValue = "true") boolean heldOnly) {
        return stagedCorporateActionService.importCsv(exchange, file, heldOnly);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping
    public PagedModel<StagedCorporateActionResponse> staged(@RequestParam(required = false) StagedCorporateActionStatus status,
                                                            Pageable pageable) {
        return new PagedModel<>(stagedCorporateActionService.staged(status, pageable));
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/{id}/promote")
    public StagedCorporateActionResponse promote(@PathVariable String id, @Valid @RequestBody CorporateActionDto reviewedAction) {
        return stagedCorporateActionService.promote(id, reviewedAction);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/{id}/reject")
    public StagedCorporateActionResponse reject(@PathVariable String id,
                                                @Valid @RequestBody StagedCorporateActionRejectRequest request) {
        return stagedCorporateActionService.reject(id, request.reviewNote());
    }
}
