package com.thiru.wealthlens.tax.planning.documents.controller;

import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.planning.documents.ConfirmationRequest;
import com.thiru.wealthlens.tax.planning.documents.DocumentService;
import com.thiru.wealthlens.tax.planning.documents.DocumentView;
import com.thiru.wealthlens.tax.planning.documents.ParseView;
import com.thiru.wealthlens.tax.planning.documents.UploadedDocumentResponse;
import com.thiru.wealthlens.tax.planning.documents.UploadedDocuments;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Uploaded certificates (TS T8; W-131d1). A {@code /me} route: the user is the token's ({@code @CallerEmail}), never the path's (W-358c1). */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/documents")
@RestController
public class DocumentController {

    private final DocumentService service;
    private final UploadedDocuments uploadedDocuments;

    /** @param taxYear the start year of the one tax year to keep; every year when left out (W-742) */
    @GetMapping
    public PagedModel<UploadedDocumentResponse> list(@CallerEmail String email, @RequestParam String profileId,
            @RequestParam Optional<Integer> taxYear, Pageable pageable) {
        return new PagedModel<>(uploadedDocuments.list(email, profileId, taxYear, pageable));
    }

    @DeleteMapping("/{documentId}")
    public void remove(@CallerEmail String email, @PathVariable String documentId) {
        uploadedDocuments.remove(email, documentId);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DocumentView upload(@CallerEmail String email, @RequestParam("file") MultipartFile file, @RequestParam String profileId,
            @RequestParam int taxYear, @RequestParam DocumentType documentType) throws IOException {
        return service.upload(email, profileId, taxYear, documentType, file.getBytes());
    }

    @GetMapping("/{documentId}/parse")
    public ParseView parse(@CallerEmail String email, @PathVariable String documentId) {
        return service.parse(email, documentId);
    }

    @PostMapping("/{documentId}/confirm")
    public ParseView confirm(@CallerEmail String email, @PathVariable String documentId, @Valid @RequestBody ConfirmationRequest request) {
        return service.confirm(email, documentId, request);
    }
}
