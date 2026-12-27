package com.thiru.wealthlens.portfolio.trade.controller;

import com.thiru.wealthlens.portfolio.trade.dto.RecordedShareEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidence;
import com.thiru.wealthlens.portfolio.trade.service.ShareEvidenceService;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Evidence belongs to one of the caller's live ledger entries. */
@RestController
@MeApi
@RequiredArgsConstructor
public class ShareEvidenceController {
    private final ShareEvidenceService service;

    @PutMapping("/holding-entries/{id}/share-evidence")
    public RecordedShareEvidence record(@CallerEmail String email, @PathVariable String id, @Valid @RequestBody ShareEvidence evidence) {
        return service.record(email, id, evidence);
    }
}
