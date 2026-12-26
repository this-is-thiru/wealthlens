package com.thiru.wealthlens.tax.planning.documents;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentRemoval;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentSettings;
import com.thiru.wealthlens.tax.planning.documents.store.StoredConfirmation;
import com.thiru.wealthlens.tax.planning.documents.store.StoredConfirmationRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocument;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocumentRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttemptRepository;
import com.thiru.wealthlens.tax.planning.jobs.JobFailure;
import com.thiru.wealthlens.tax.planning.jobs.JobFailureRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The documents a profile holds, listed and removed by their owner (W-742), so one is found again after its upload's answer is gone. */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class UploadedDocuments {

    private final DocumentSettings settings;
    private final TaxProfileService profiles;
    private final DocumentService documentService;
    private final StoredDocumentRepository documents;
    private final StoredParseAttemptRepository attempts;
    private final StoredConfirmationRepository confirmations;
    private final DocumentRemoval removal;
    private final JobFailureRepository jobFailures;

    /** A page of the profile's documents, the latest upload first; of one tax year where its start year is given. */
    @Transactional(readOnly = true)
    public Page<UploadedDocumentResponse> list(String email, String profileId, Optional<Integer> taxYear, Pageable pageable) {
        DocumentSwitch.requireEnabled(settings);
        profiles.owned(email, profileId);
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "uploadedAt").and(Sort.by("id")));
        Page<StoredDocument> page = taxYear.map(year -> documents.findByProfileIdAndTaxYearStart(profileId, year, newestFirst))
                .orElseGet(() -> documents.findByProfileId(profileId, newestFirst));
        Map<String, StoredParseAttempt> latest = attempts.findByDocumentIdIn(page.map(StoredDocument::getId).getContent()).stream()
                .collect(Collectors.toMap(StoredParseAttempt::getDocumentId, Function.identity(),
                        BinaryOperator.maxBy(StoredParseAttempt.OLDEST_FIRST)));
        List<String> readings = latest.values().stream().map(StoredParseAttempt::getId).toList();
        Set<String> confirmed = confirmations.findAllById(readings).stream().map(StoredConfirmation::getId).collect(Collectors.toSet());
        return page.map(document -> response(document, Optional.ofNullable(latest.get(document.getId())), confirmed));
    }

    /**
     * Deletes the document, its file, every reading of it and any confirmation, so it is compared with no draft from now on. What a
     * draft already holds was entered in the draft and stays.
     *
     * @throws com.thiru.wealthlens.shared.exception.BadRequestException if the account holds no such document
     */
    public void remove(String email, String documentId) {
        DocumentSwitch.requireEnabled(settings);
        StoredDocument document = documentService.owned(email, documentId);
        removal.removeAll(List.of(document));
        jobFailures.deleteBySubjectIn(List.of(JobFailure.forDocument(documentId)));
        log.info("Deleted document {} at its owner's word", documentId);
    }

    private static UploadedDocumentResponse response(StoredDocument document, Optional<StoredParseAttempt> latest, Set<String> confirmed) {
        return new UploadedDocumentResponse(document.getId(), document.getProfileId(), TaxYearId.of(document.getTaxYearStart()).label(),
                document.getDocumentType(), document.getPageCount(), document.getUploadedAt(), latest.map(StoredParseAttempt::getOutcome),
                latest.map(StoredParseAttempt::getId).filter(confirmed::contains).isPresent());
    }
}
