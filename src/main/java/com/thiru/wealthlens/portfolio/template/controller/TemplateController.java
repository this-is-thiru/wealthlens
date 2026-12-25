package com.thiru.wealthlens.portfolio.template.controller;

import com.thiru.wealthlens.portfolio.export.service.EntityExportService;
import com.thiru.wealthlens.portfolio.importing.service.parser.AssetRequestParser;
import com.thiru.wealthlens.shared.web.Attachments;
import com.thiru.wealthlens.shared.web.PublicApi;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@PublicApi
@RestController
public class TemplateController {

    private final EntityExportService entityExportService;

    @GetMapping
    public ResponseEntity<InputStreamResource> getTemplate() {
        return Attachments.answer(entityExportService.template());
    }

    @GetMapping("/fields")
    public List<String> getTemplateFields() {
        return AssetRequestParser.columns();
    }
}
