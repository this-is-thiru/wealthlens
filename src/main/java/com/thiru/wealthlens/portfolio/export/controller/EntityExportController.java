package com.thiru.wealthlens.portfolio.export.controller;

import com.thiru.wealthlens.portfolio.export.dto.EntityExportRequest;
import com.thiru.wealthlens.portfolio.export.service.EntityExportService;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.Attachments;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.FileStream;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@MeApi
@RestController
public class EntityExportController {

    private final EntityExportService entityExportService;

    @PostMapping("/stocks/download")
    public ResponseEntity<InputStreamResource> downloadPortfolio(@CallerEmail String email, @Valid @RequestBody EntityExportRequest entityExportRequest) {

        FileStream fileStream = entityExportService.export(UserMail.from(email), entityExportRequest);
        return Attachments.answer(fileStream);
    }

    @GetMapping("/holding-entries/download")
    public ResponseEntity<InputStreamResource> downloadHoldingEntries(@CallerEmail String email, @ParameterObject HoldingEntryFilter filter) {
        return Attachments.answer(entityExportService.holdingEntries(UserMail.from(email), filter));
    }

}
