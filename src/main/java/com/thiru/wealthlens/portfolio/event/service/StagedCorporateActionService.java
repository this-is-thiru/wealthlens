package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionRefusal;
import com.thiru.wealthlens.portfolio.event.dto.ExchangeFileRefusal;
import com.thiru.wealthlens.portfolio.event.dto.StagedCorporateActionImportResult;
import com.thiru.wealthlens.portfolio.event.dto.StagedCorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.dto.StagedSourceKey;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionRefusalReason;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.service.HeldInstrumentsLookup.HeldInstruments;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.ParsedCsv;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.ParsedRow;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.RegisteredAliases;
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
        RegisteredAliases aliases = instrumentAliasService.registeredAliases();
        return rows.map(row -> response(row, aliases));
    }

    /**
     * Parses one exchange CSV and stages the new held (or all) structural rows; counts every skip. What the rows are checked
     * against is read once, and they are saved together, so a long list costs no trip to the database per row (W-540q7).
     */
    public StagedCorporateActionImportResult importCsv(String exchange, MultipartFile file, boolean heldOnly) {
        String normalized = exchange == null ? "" : exchange.strip().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw ExchangeFileRefusal.of(ExchangeFileRefusal.Reason.EXCHANGE_NEEDED, "Exchange is missing; it is one of " + supportedExchanges());
        }
        ExchangeCorporateActionParser parser = parsers.stream().filter(candidate -> candidate.exchange().equals(normalized))
                .findFirst().orElseThrow(() -> ExchangeFileRefusal.of(ExchangeFileRefusal.Reason.EXCHANGE_NOT_KNOWN, "Exchange \"" + exchange + "\" is not one of "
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
            if (heldOnly && !mayBeHeld(row, stockCodeOf(parser, row.exchangeCode(), row.rawIsin(), aliases), held)) {
                skippedNotHeld++;
                notHeldCodes.add(row.exchangeCode());
                continue;
            }
            if (!known.add(new StagedSourceKey(row.exchangeCode(), row.exDate(), row.rawPurpose()))) {
                skippedDuplicate++;
                continue;
            }
            staged.add(stagedRow(normalized, row));
        }
        stagedCorporateActionRepository.saveAll(staged);
        log.info("Imported {} corporate-action rows from {}: {} staged, {} duplicate, {} not held, {} non-structural",
                csv.rows().size(), normalized, staged.size(), skippedDuplicate, skippedNotHeld, csv.skippedNonStructural());
        return new StagedCorporateActionImportResult(staged.size(), skippedDuplicate, skippedNotHeld, csv.skippedNonStructural(),
                List.copyOf(notHeldCodes));
    }

    /**
     * Records the reviewer's confirmed action and marks the staged row {@code PROMOTED}; never performs it. Refused while the stock is not
     * on file, and for another stock than the row's: an event recorded on the wrong stock changes the wrong holdings (W-650e).
     */
    public StagedCorporateActionResponse promote(String id, CorporateActionDto reviewedAction) {
        StagedCorporateActionEntity staged = requirePending(id);
        RegisteredAliases aliases = instrumentAliasService.registeredAliases();
        requireSameStock(staged, reviewedAction.getStockCode(), aliases);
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
        return response(staged, aliases);
    }

    /** Marks the staged row {@code REJECTED} with the reviewer's note; its source key prevents re-staging. */
    public StagedCorporateActionResponse reject(String id, String reviewNote) {
        StagedCorporateActionEntity staged = requirePending(id);
        staged.setStatus(StagedCorporateActionStatus.REJECTED);
        staged.setReviewNote(reviewNote);
        stagedCorporateActionRepository.save(staged);
        log.info("Staged corporate action {} rejected", id);
        return response(staged, instrumentAliasService.registeredAliases());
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

    private StagedCorporateActionResponse response(StagedCorporateActionEntity row, RegisteredAliases aliases) {
        Optional<String> stockCode = stockCodeOf(row, aliases);
        LocalDate day = row.getExDate() != null ? row.getExDate() : row.getRecordDate();
        String isin = row.getIsin() != null || day == null ? row.getIsin()
                : stockCode.map(code -> aliases.isinsOn(code, day)).filter(isins -> isins.size() == 1).map(List::getFirst).orElse(null);
        return StagedCorporateActionResponse.of(row, stockCode.orElse(null), isin);
    }

    private void requireSameStock(StagedCorporateActionEntity staged, String reviewedCode, RegisteredAliases aliases) {
        String named = staged.getSourceExchange() + "'s " + staged.getExchangeCode() + " (" + staged.getCompanyName() + ")";
        String stockCode = stockCodeOf(staged, aliases).orElseThrow(() -> CorporateActionRefusal.of(
                CorporateActionRefusalReason.STOCK_NOT_ON_FILE, named
                + " is not on file; confirm the instrument with the exchange's list first"));
        if (!stockCode.equals(reviewedCode)) {
            throw CorporateActionRefusal.of(CorporateActionRefusalReason.ANOTHER_STOCK, named + " is " + stockCode + ", not " + reviewedCode);
        }
    }

    private Optional<String> stockCodeOf(StagedCorporateActionEntity row, RegisteredAliases aliases) {
        ExchangeCorporateActionParser parser = parsers.stream()
                .filter(candidate -> candidate.exchange().equals(row.getSourceExchange())).findFirst().orElseThrow();
        return stockCodeOf(parser, row.getExchangeCode(), row.getIsin(), aliases);
    }

    /** By the row's ISIN, else by the exchange's own name for it: never by a name that only looks the same. */
    private static Optional<String> stockCodeOf(ExchangeCorporateActionParser parser, String exchangeCode, String isin,
                                                RegisteredAliases aliases) {
        return Optional.ofNullable(isin).flatMap(value -> aliases.stockCodeOf(InstrumentAliasKind.ISIN, value))
                .or(() -> aliases.stockCodeOf(parser.identifierKind(), exchangeCode));
    }

    /** A row whose stock is not on file but is named as a held one is staged for the reviewer rather than dropped unseen. */
    private static boolean mayBeHeld(ParsedRow row, Optional<String> stockCode, HeldInstruments held) {
        return held.holds(stockCode.orElse(row.exchangeCode()), row.rawIsin())
                || stockCode.isEmpty() && held.stockCodes().contains(row.symbol());
    }

    private static StagedCorporateActionEntity stagedRow(String exchange, ParsedRow row) {
        StagedCorporateActionEntity staged = new StagedCorporateActionEntity();
        staged.setSourceExchange(exchange);
        staged.setExchangeCode(row.exchangeCode());
        staged.setIsin(row.rawIsin());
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
                .orElseThrow(() -> CorporateActionRefusal.of(CorporateActionRefusalReason.NOT_ON_FILE,
                        "No staged corporate action found with id: " + id));
        if (staged.getStatus() != StagedCorporateActionStatus.PENDING_REVIEW) {
            throw CorporateActionRefusal.of(CorporateActionRefusalReason.ALREADY_DECIDED, "Staged corporate action " + id + " is " + staged.getStatus()
                    + ", not PENDING_REVIEW");
        }
        return staged;
    }
}
