package com.thiru.wealthlens.corporate.service;

import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.StagedCorporateActionImportResult;
import com.thiru.wealthlens.corporate.dto.StagedCorporateActionResponse;
import com.thiru.wealthlens.corporate.dto.StagedSourceKey;
import com.thiru.wealthlens.corporate.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.corporate.service.HeldInstrumentsLookup.HeldInstruments;
import com.thiru.wealthlens.corporate.service.parser.ExchangeCorporateActionParser;
import com.thiru.wealthlens.corporate.service.parser.ExchangeCorporateActionParser.ParsedCsv;
import com.thiru.wealthlens.corporate.service.parser.ExchangeCorporateActionParser.ParsedRow;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.RegisteredAliases;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Reviewing staged exchange corporate actions (W-540q1, W-540q2): importing NSE/BSE CSV rows into the queue, listing them,
 * promoting one through {@link CorporateActionService#addCorporateAction} without performing it, or rejecting it with a note.
 * A staged row leaves {@code PENDING_REVIEW} once; its unique source key keeps a rejected row from being staged again by a
 * later upload.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class StagedCorporateActionService {

    private final StagedCorporateActionRepository stagedCorporateActionRepository;
    private final CorporateActionService corporateActionService;
    private final CorporateActionRepository corporateActionRepository;
    private final List<ExchangeCorporateActionParser> parsers;
    private final HeldInstrumentsLookup heldInstrumentsLookup;
    private final InstrumentAliasService instrumentAliasService;

    /** A page of staged rows, optionally by status; newest ex-date first, then id. */
    @Transactional(readOnly = true)
    public Page<StagedCorporateActionResponse> staged(StagedCorporateActionStatus status, Pageable pageable) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "exDate").and(Sort.by("id")));
        Page<StagedCorporateActionEntity> rows = status == null
                ? stagedCorporateActionRepository.findAll(ordered)
                : stagedCorporateActionRepository.findByStatus(status, ordered);
        return rows.map(StagedCorporateActionResponse::from);
    }

    /**
     * Parses one exchange CSV and stages the new held (or all) structural rows; counts every skip. What the rows are checked
     * against is read once, and they are saved together, so a long list costs no trip to the database per row (W-540q7).
     */
    public StagedCorporateActionImportResult importCsv(String exchange, MultipartFile file, boolean heldOnly) {
        String normalized = exchange == null ? "" : exchange.strip().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new BadRequestException("Exchange is missing; it is one of " + supportedExchanges());
        }
        ExchangeCorporateActionParser parser = parsers.stream().filter(candidate -> candidate.exchange().equals(normalized))
                .findFirst().orElseThrow(() -> new BadRequestException("Exchange \"" + exchange + "\" is not one of "
                        + supportedExchanges()));
        ParsedCsv csv = parse(parser, file);
        HeldInstruments held = heldInstrumentsLookup.held();
        RegisteredAliases aliases = instrumentAliasService.registeredAliases();
        Set<StagedSourceKey> known = new HashSet<>(stagedCorporateActionRepository.findSourceKeys(normalized));
        List<StagedCorporateActionEntity> staged = new ArrayList<>();
        int skippedDuplicate = 0;
        int skippedNotHeld = 0;
        Set<String> notHeldCodes = new LinkedHashSet<>();
        for (ParsedRow row : csv.rows()) {
            String stockCode = resolveStockCode(row, held, aliases);
            String isin = resolveIsin(row, stockCode, aliases);
            if (heldOnly && !held.holds(stockCode, isin)) {
                skippedNotHeld++;
                notHeldCodes.add(stockCode);
                continue;
            }
            if (!known.add(new StagedSourceKey(stockCode, row.exDate(), row.rawPurpose()))) {
                skippedDuplicate++;
                continue;
            }
            staged.add(stagedRow(normalized, stockCode, isin, row));
        }
        stagedCorporateActionRepository.saveAll(staged);
        log.info("Imported {} corporate-action rows from {}: {} staged, {} duplicate, {} not held, {} non-structural",
                csv.rows().size(), normalized, staged.size(), skippedDuplicate, skippedNotHeld, csv.skippedNonStructural());
        return new StagedCorporateActionImportResult(staged.size(), skippedDuplicate, skippedNotHeld, csv.skippedNonStructural(),
                List.copyOf(notHeldCodes));
    }

    /** Records the reviewer's confirmed action and marks the staged row {@code PROMOTED}; never performs it. */
    public StagedCorporateActionResponse promote(String id, CorporateActionDto reviewedAction) {
        StagedCorporateActionEntity staged = requirePending(id);
        corporateActionService.addCorporateAction(reviewedAction);
        CorporateActionEntity recorded = corporateActionRepository
                .findByStockCodeAndRecordDateAndOrderByPriorityAsc(reviewedAction.getStockCode(), reviewedAction.getRecordDate())
                .stream().filter(action -> action.getType() == reviewedAction.getType()).findFirst()
                .orElseThrow(() -> new IllegalStateException("Corporate action was recorded for " + reviewedAction.getStockCode()
                        + " but could not be read back"));
        staged.setStatus(StagedCorporateActionStatus.PROMOTED);
        staged.setPromotedActionId(recorded.getId());
        stagedCorporateActionRepository.save(staged);
        log.info("Staged corporate action {} promoted to recorded action {}", id, recorded.getId());
        return StagedCorporateActionResponse.from(staged);
    }

    /** Marks the staged row {@code REJECTED} with the reviewer's note; its source key prevents re-staging. */
    public StagedCorporateActionResponse reject(String id, String reviewNote) {
        StagedCorporateActionEntity staged = requirePending(id);
        staged.setStatus(StagedCorporateActionStatus.REJECTED);
        staged.setReviewNote(reviewNote);
        stagedCorporateActionRepository.save(staged);
        log.info("Staged corporate action {} rejected", id);
        return StagedCorporateActionResponse.from(staged);
    }

    private String supportedExchanges() {
        return parsers.stream().map(ExchangeCorporateActionParser::exchange).sorted().toList().toString();
    }

    private static ParsedCsv parse(ExchangeCorporateActionParser parser, MultipartFile file) {
        try (InputStream input = file.getInputStream()) {
            return parser.parse(input);
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }

    private static String resolveStockCode(ParsedRow row, HeldInstruments held, RegisteredAliases aliases) {
        String rawCode = row.stockCode();
        if (held.stockCodes().contains(rawCode)) {
            return rawCode;
        }
        Optional<String> aliased = aliases.stockCodeOfValue(rawCode);
        if (aliased.isPresent()) {
            return aliased.get();
        }
        if (row.symbol() != null && held.stockCodes().contains(row.symbol())) {
            return row.symbol();
        }
        return rawCode;
    }

    private static String resolveIsin(ParsedRow row, String stockCode, RegisteredAliases aliases) {
        if (row.rawIsin() != null) {
            return row.rawIsin();
        }
        LocalDate day = row.exDate() != null ? row.exDate() : row.recordDate();
        return day == null ? null : aliases.isinOn(stockCode, day).orElse(null);
    }

    private static StagedCorporateActionEntity stagedRow(String exchange, String stockCode, String isin, ParsedRow row) {
        StagedCorporateActionEntity staged = new StagedCorporateActionEntity();
        staged.setSourceExchange(exchange);
        staged.setStockCode(stockCode);
        staged.setIsin(isin);
        staged.setCompanyName(row.companyName());
        staged.setRawPurpose(row.rawPurpose());
        staged.setExDate(row.exDate());
        staged.setRecordDate(row.recordDate());
        staged.setProposedType(row.proposal().type());
        staged.setProposedPayloadJson(row.proposal().payloadJson());
        staged.setStatus(StagedCorporateActionStatus.PENDING_REVIEW);
        return staged;
    }

    private StagedCorporateActionEntity requirePending(String id) {
        StagedCorporateActionEntity staged = stagedCorporateActionRepository.findForDecision(id)
                .orElseThrow(() -> new BadRequestException("No staged corporate action found with id: " + id));
        if (staged.getStatus() != StagedCorporateActionStatus.PENDING_REVIEW) {
            throw new BadRequestException("Staged corporate action " + id + " is " + staged.getStatus()
                    + ", not PENDING_REVIEW");
        }
        return staged;
    }
}
