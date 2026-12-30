package com.thiru.wealthlens.tax.planning.documents;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.ConfirmationRefusal.Reason;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentConfirmation;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.IngestedDocument;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.tax.planning.documents.parser.DocumentContent;
import com.thiru.wealthlens.tax.planning.documents.parser.DocumentParsers;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentBytes;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentSettings;
import com.thiru.wealthlens.tax.planning.documents.store.StoredConfirmation;
import com.thiru.wealthlens.tax.planning.documents.store.StoredConfirmationRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocument;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocumentRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttemptRepository;
import com.thiru.wealthlens.tax.planning.documents.store.UploadRefusal;
import com.thiru.wealthlens.tax.planning.jobs.ParseRequests;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Upload, reading and confirmation of a certificate (TS T8; W-131d1, D-765). Every entry checks the switch first (C2a) and the
 * owner second: a document of another account or of a held profile is refused in the words an absent one is. An upload is
 * accepted for a form some parser reads and a year whose pack has its layout (C4a), and is read in the background (W-131c). A
 * confirmation is refused unless the PAN the document is for is the profile's (B9-73, C3a; a statement's too, W-455b).
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class DocumentService {

    private static final String NO_SUCH_DOCUMENT = "This account holds no such document";
    /** The facts that mark the PAN a document is for: an employee's on a certificate, the assessee's on a statement (W-455b). */
    private static final Set<String> DOCUMENT_PAN = Set.of("EMPLOYEE_PAN", "ASSESSEE_PAN");

    private final DocumentSettings settings;
    private final TaxProfileService profiles;
    private final StoredDocumentRepository documents;
    private final StoredParseAttemptRepository attempts;
    private final StoredConfirmationRepository confirmations;
    private final DocumentBytes bytes;
    private final DocumentParsers parsers;
    private final TaxLaw taxLaw;
    private final TaxAccessLog accessLog;
    private final ParseRequests parseRequests;
    private final Clock clock;

    public DocumentView upload(String email, String profileId, int taxYear, DocumentType type, byte[] file) {
        DocumentSwitch.requireEnabled(settings);
        profiles.owned(email, profileId);
        TaxYearId year = TaxYearId.of(taxYear);
        if (!parsers.byType().containsKey(type)) {
            throw UploadRefusal.typeNotRead(type);
        }
        layout(year, type).orElseThrow(() -> UploadRefusal.yearNotRead(type, year));
        if (file.length == 0) {
            throw UploadRefusal.empty();
        }
        DocumentContent content = new DocumentContent(file);
        Optional<StoredDocument> stored = documents.findByProfileIdAndSha256(profileId, content.sha256());
        if (stored.isPresent()) {
            return DocumentView.of(stored.get().toRecord(), false);
        }
        String documentId = UUID.randomUUID().toString();
        int pages = bytes.store(documentId, content, type);
        IngestedDocument document = new IngestedDocument(documentId, profileId, year, type, content.sha256(), now(), pages);
        StoredDocument toStore = StoredDocument.of(document);
        toStore.setScanned(settings.scan().enabled());
        try {
            documents.save(toStore);
        } catch (DataIntegrityViolationException sameBytesAtOnce) {
            return DocumentView.of(documents.findByProfileIdAndSha256(profileId, content.sha256()).orElseThrow().toRecord(), false);
        }
        parseRequests.request();
        log.info("Stored document {} of {} pages", documentId, pages);
        return DocumentView.of(document, true);
    }

    public ParseView parse(String email, String documentId) {
        DocumentSwitch.requireEnabled(settings);
        StoredDocument document = owned(email, documentId);
        accessLog.record(email, ReadSubject.DOCUMENT, documentId);
        return view(document, profiles.owned(email, document.getProfileId()));
    }

    public ParseView confirm(String email, String documentId, ConfirmationRequest request) {
        DocumentSwitch.requireEnabled(settings);
        StoredDocument document = owned(email, documentId);
        TaxpayerProfile profile = profiles.owned(email, document.getProfileId());
        if (request.attemptId() == null || request.attemptId().isBlank()) {
            throw new BadRequestException("A confirmation needs the attemptId of the reading it confirms");
        }
        ParseAttempt attempt = latest(documentId).filter(read -> read.attemptId().equals(request.attemptId()))
                .orElseThrow(() -> ConfirmationRefusal.of(Reason.NOT_THE_LATEST_READING,
                        "Only the latest reading of this document can be confirmed"));
        if (attempt.outcome() == ParseOutcome.FAILED) {
            throw ConfirmationRefusal.of(Reason.READING_FAILED, "A reading that failed has nothing to confirm");
        }
        if (confirmations.existsById(attempt.attemptId())) {
            throw ConfirmationRefusal.of(Reason.ALREADY_CONFIRMED, "This reading is already confirmed");
        }
        CertificateLayout layout = layout(document.toRecord().taxYear(), document.getDocumentType()).orElseThrow();
        Map<String, ExtractedValue> accepted = ConfirmedRows.accepted(attempt, layout, request);
        CertificateLayout.PrintedLine panLine = panLine(layout);
        requireProfilesPan(accepted, panLine, profile);
        confirmations.save(StoredConfirmation.of(new DocumentConfirmation(attempt.attemptId(), email, now(), accepted,
                Set.copyOf(request.rejected()))));
        log.info("Confirmed reading {} of document {}", attempt.attemptId(), documentId);
        accessLog.record(email, ReadSubject.DOCUMENT, documentId);
        return view(document, profile);
    }

    private static void requireProfilesPan(Map<String, ExtractedValue> accepted, CertificateLayout.PrintedLine panLine, TaxpayerProfile profile) {
        if (panCheck(accepted.get(panLine.path()), profile) == ParseView.PanCheck.MATCHES) {
            return;
        }
        throw accepted.containsKey(panLine.path())
                ? ConfirmationRefusal.at(panLine.path(), Reason.PAN_OF_ANOTHER, "This document is for another PAN than the profile's")
                : ConfirmationRefusal.at(panLine.path(), Reason.PAN_NOT_READ,
                        "The document's PAN (" + panLine.label() + ") is not read: correct it to confirm");
    }

    private ParseView view(StoredDocument document, TaxpayerProfile profile) {
        Optional<ParseAttempt> attempt = latest(document.getId());
        if (attempt.isEmpty()) {
            return new ParseView(document.getId(), ParseView.State.WAITING, Optional.empty(), ParseView.PanCheck.NOT_READ, false);
        }
        String panPath = panLine(layout(document.toRecord().taxYear(), document.getDocumentType()).orElseThrow()).path();
        Optional<ExtractedValue> pan = attempt.get().extractedFields().stream().filter(field -> field.fieldPath().equals(panPath))
                .findFirst().flatMap(ExtractedField::interpretedValue);
        return new ParseView(document.getId(), ParseView.State.READ, Optional.of(ParseView.Reading.of(attempt.get())),
                panCheck(pan.orElse(null), profile), confirmations.existsById(attempt.get().attemptId()));
    }

    StoredDocument owned(String email, String documentId) {
        StoredDocument document = documents.findById(documentId).orElseThrow(() -> new BadRequestException(NO_SUCH_DOCUMENT));
        try {
            profiles.owned(email, document.getProfileId());
        } catch (BadRequestException notTheCallers) {
            throw new BadRequestException(NO_SUCH_DOCUMENT);
        }
        return document;
    }

    private Optional<ParseAttempt> latest(String documentId) {
        return attempts.findByDocumentIdIn(List.of(documentId)).stream().max(StoredParseAttempt.OLDEST_FIRST)
                .map(StoredParseAttempt::toRecord);
    }

    private Optional<CertificateLayout> layout(TaxYearId year, DocumentType type) {
        return taxLaw.certificate(year, new CertificateCode(type.name()));
    }

    private static CertificateLayout.PrintedLine panLine(CertificateLayout layout) {
        return layout.lines().stream().filter(line -> line.fact().filter(DOCUMENT_PAN::contains).isPresent()).findFirst()
                .orElseThrow(() -> new IllegalStateException(layout.code() + " names no line of " + DOCUMENT_PAN));
    }

    private static ParseView.PanCheck panCheck(ExtractedValue pan, TaxpayerProfile profile) {
        if (!(pan instanceof ExtractedValue.TextRead words)) {
            return ParseView.PanCheck.NOT_READ;
        }
        return normal(words.text()).equals(normal(profile.getPan())) ? ParseView.PanCheck.MATCHES : ParseView.PanCheck.DIFFERS;
    }

    private static String normal(String pan) {
        return pan == null ? "" : pan.trim().toUpperCase(Locale.ROOT);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }
}
