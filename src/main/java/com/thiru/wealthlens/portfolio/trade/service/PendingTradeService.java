package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.PendingAnswerRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.PendingAnswerRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.PendingReasonCount;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeFilter;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.money.TMoney;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unified store operations for {@code portfolio.pending_trades} (W-540b2, C1, R2 – R5): listing, resolution validation,
 * idempotent state transitions with audit metadata, and group lookups.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class PendingTradeService {

    private static final Sort IN_TRADE_ORDER = Sort.by("transactionDate", "executedAt", "fileRow");
    /** A row still waiting among the answered has no answer, so it comes last (W-835). */
    private static final Sort LATEST_ANSWER_FIRST = Sort.by(Sort.Order.desc("resolvedAt").nullsLast(), Sort.Order.asc("id"));

    private final PendingTradeRepository pendingTradeRepository;
    private final AccountHolders accountHolders;
    private final InstrumentService instrumentService;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public Page<PendingTradeResponse> list(UserMail userMail, List<PendingTradeStatus> statuses, List<PendingReasonCode> reasons,
            PendingTradeFilter filter, Pageable pageable) {
        List<PendingTradeStatus> wanted = statuses.isEmpty() ? List.of(PendingTradeStatus.PENDING) : statuses;
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                wanted.stream().allMatch(status -> status == PendingTradeStatus.PENDING) ? IN_TRADE_ORDER : LATEST_ANSWER_FIRST);
        Page<PendingTradeEntity> page = pendingTradeRepository.findAll(
                new PendingTradeSearch(userMail, wanted, reasons, filter).matching(), ordered);
        return new PageImpl<>(responses(page.getContent()), page.getPageable(), page.getTotalElements());
    }

    /** The waiting trades the filter keeps, counted by the reason each waits for (W-712, W-912). */
    @Transactional(readOnly = true)
    public List<PendingReasonCount> countsByReason(UserMail userMail, PendingTradeFilter filter) {
        CriteriaBuilder criteria = entityManager.getCriteriaBuilder();
        CriteriaQuery<PendingReasonCount> counts = criteria.createQuery(PendingReasonCount.class);
        Root<PendingTradeEntity> row = counts.from(PendingTradeEntity.class);
        counts.select(criteria.construct(PendingReasonCount.class, row.get("reasonCode"), criteria.count(row),
                        criteria.sum(criteria.prod(row.<Double>get("quantity"), row.<Double>get("price")))))
                .where(new PendingTradeSearch(userMail, List.of(PendingTradeStatus.PENDING), List.of(), filter).matching()
                        .toPredicate(row, counts, criteria))
                .groupBy(row.get("reasonCode")).orderBy(criteria.asc(row.get("reasonCode")));
        return entityManager.createQuery(counts).getResultList().stream()
                .map(count -> new PendingReasonCount(count.reasonCode(), count.count(), TMoney.scale(count.valueRupees()))).toList();
    }

    private List<PendingTradeResponse> responses(List<PendingTradeEntity> rows) {
        Map<String, String> names = accountHolders.names(rows.stream().map(PendingTradeEntity::getAccountHolderId).toList());
        Map<String, InstrumentKind> kinds = instrumentService.kindsOf(rows.stream().map(PendingTradeEntity::getStockCode)
                .collect(Collectors.toSet()));
        return rows.stream().map(row -> PendingTradeResponse.from(row, names, kinds)).toList();
    }

    @Transactional(readOnly = true)
    public PendingTradeEntity findOwned(UserMail userMail, String id) {
        return pendingTradeRepository.findByIdAndEmail(id, userMail.getEmail())
                .orElseThrow(() -> PendingAnswerRefusal.of(Reason.NOT_ON_FILE, "No pending trade " + id + " of yours"));
    }

    /** The caller's pending trades of these ids as they are stored now, in the order asked (W-733). */
    @Transactional(readOnly = true)
    public List<PendingTradeResponse> asStored(UserMail userMail, List<String> ids) {
        return responses(ids.stream().map(id -> findOwned(userMail, id)).toList());
    }

    @Transactional(readOnly = true)
    public List<PendingTradeEntity> findGroup(UserMail userMail, String groupId) {
        List<PendingTradeEntity> rows = pendingTradeRepository.findByEmailAndGroupIdOrderByExecutedAtAscFileRowAsc(
                userMail.getEmail(), groupId);
        if (rows.isEmpty()) {
            throw PendingAnswerRefusal.of(Reason.NOT_ON_FILE, "No pending trade group " + groupId + " of yours");
        }
        return rows;
    }

    @Transactional(readOnly = true)
    public List<PendingTradeEntity> openRows(UserMail userMail) {
        return pendingTradeRepository.findByEmailAndStatusInOrder(userMail.getEmail(), PendingTradeStatus.PENDING);
    }

    @Transactional(readOnly = true)
    public List<PendingTradeEntity> openRows(HoldingKey key) {
        return pendingTradeRepository.findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(
                key.email(), key.stockCode(), key.brokerName(), key.accountHolderId(), PendingTradeStatus.PENDING);
    }

    /** Every open UNKNOWN_INSTRUMENT row across all users, in trade order, for post-alias-registration release (W-596 C3). */
    @Transactional(readOnly = true)
    public List<PendingTradeEntity> openUnknownInstruments() {
        return pendingTradeRepository.findByStatusAndReasonCodeInTradeOrder(
                PendingTradeStatus.PENDING, PendingReasonCode.UNKNOWN_INSTRUMENT);
    }

    public void validateRequest(PendingTradeResolutionRequest request, boolean multiRowGroup) {
        if (request.resolution() == PendingTradeResolution.TENDER) {
            validateTender(request);
            return;
        }
        if (request.acceptedQuantity() != null) {
            throw PendingAnswerRefusal.of(Reason.ACCEPTED_SHARES_NOT_EXPECTED, "acceptedQuantity is only accepted with TENDER");
        }
        boolean hasQtyOrPrice = request.quantity() != null || request.price() != null;
        boolean hasAction = request.corporateActionId() != null && !request.corporateActionId().isBlank();
        boolean hasCorrections = hasQtyOrPrice || hasAction;
        if (request.resolution() == PendingTradeResolution.RECORD_CORRECTED && !hasCorrections) {
            throw PendingAnswerRefusal.of(Reason.NOTHING_CORRECTED,
                    "RECORD_CORRECTED requires at least one correction (quantity, price or corporateActionId)");
        }
        if (request.resolution() != PendingTradeResolution.RECORD_CORRECTED && hasCorrections) {
            throw PendingAnswerRefusal.of(Reason.CORRECTIONS_NOT_EXPECTED, "Corrections are only accepted with RECORD_CORRECTED");
        }
        validateCorrectedValues(request, multiRowGroup && hasQtyOrPrice);
    }

    private static void validateTender(PendingTradeResolutionRequest request) {
        boolean hasQtyOrPrice = request.quantity() != null || request.price() != null;
        boolean hasAction = request.corporateActionId() != null && !request.corporateActionId().isBlank();
        if (hasQtyOrPrice || hasAction) {
            throw PendingAnswerRefusal.of(Reason.CORRECTIONS_NOT_EXPECTED, "Corrections are only accepted with RECORD_CORRECTED");
        }
        if (request.acceptedQuantity() == null || request.acceptedQuantity() < 0) {
            throw PendingAnswerRefusal.of(Reason.ACCEPTED_SHARES_MISSING, "A TENDER resolution needs an acceptedQuantity of zero or more");
        }
    }

    private static void validateCorrectedValues(PendingTradeResolutionRequest request, boolean qtyOrPriceOnGroup) {
        if (request.quantity() != null && request.quantity() <= 0) {
            throw PendingAnswerRefusal.of(Reason.QUANTITY_NOT_ABOVE_NIL, "Corrected quantity must be greater than zero");
        }
        if (request.price() != null && request.price() < 0) {
            throw PendingAnswerRefusal.of(Reason.PRICE_BELOW_NIL, "Corrected price cannot be negative");
        }
        if (qtyOrPriceOnGroup) {
            throw PendingAnswerRefusal.of(Reason.CORRECTED_ONE_BY_ONE,
                    "Quantity or price overrides cannot be applied to a multi-row group; resolve each row individually");
        }
    }

    /**
     * Checks whether {@code row} is already resolved with {@code requested}. Returns {@code true} when idempotent (same
     * resolution already applied), {@code false} when still {@code PENDING}, and throws {@link BadRequestException} on conflict.
     */
    public boolean isAlreadyResolvedAs(PendingTradeEntity row, PendingTradeResolution requested) {
        if (row.getStatus() == PendingTradeStatus.PENDING) {
            return false;
        }
        if (row.getResolution() == requested) {
            return true;
        }
        throw PendingAnswerRefusal.of(Reason.ALREADY_ANSWERED, "Pending trade " + row.getId() + " was already resolved as " + row.getResolution()
                + " (" + row.getStatus() + ") and cannot be resolved as " + requested);
    }

    /** Refuses resolving a WAITING_BEHIND row while an earlier answerable row of the same holding key is still pending. */
    @Transactional(readOnly = true)
    public void requireNotBlockedBehindEarlier(PendingTradeEntity row) {
        if (row.getReasonCode() != PendingReasonCode.WAITING_BEHIND) {
            return;
        }
        List<PendingTradeEntity> openForKey = pendingTradeRepository
                .findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusAndReasonCodeInOrderByExecutedAtAscFileRowAsc(
                        row.getEmail(), row.getStockCode(), row.getBrokerName(), row.getAccountHolderId(),
                        PendingTradeStatus.PENDING,
                        List.of(PendingReasonCode.RESEMBLES_RECORDED, PendingReasonCode.REFUSED_ON_RELEASE,
                                PendingReasonCode.WAITING_BEHIND, PendingReasonCode.INSIDE_TENDER_WINDOW,
                                PendingReasonCode.OFFSETTING_PAIR, PendingReasonCode.EXCEEDS_HOLDING,
                                PendingReasonCode.UNKNOWN_INSTRUMENT, PendingReasonCode.REBUILD_REFUSED));
        Optional<PendingTradeEntity> answerFirst = openForKey.stream()
                .filter(other -> other.getReasonCode() != PendingReasonCode.WAITING_BEHIND).findFirst()
                .or(() -> openForKey.stream().findFirst());
        if (answerFirst.isEmpty() || !answerFirst.get().getId().equals(row.getId())) {
            throw PendingAnswerRefusal.waitsBehind(answerFirst.map(PendingTradeEntity::getId),
                    "Pending trade " + row.getId() + " waits behind an earlier " + row.getStockCode()
                    + " row; resolve that one first");
        }
    }

    public PendingTradeEntity resolveNonRecording(String id, String resolvedBy, PendingTradeResolution resolution, String note) {
        PendingTradeEntity row = pendingTradeRepository.findById(id).orElseThrow();
        applyNonRecording(row, resolvedBy, resolution, note);
        return pendingTradeRepository.save(row);
    }

    public List<PendingTradeEntity> resolveGroupNonRecording(
            List<PendingTradeEntity> rows, String resolvedBy, PendingTradeResolution resolution, String note) {
        for (PendingTradeEntity row : rows) {
            applyNonRecording(row, resolvedBy, resolution, note);
        }
        return pendingTradeRepository.saveAll(rows);
    }

    public static String serializeCorrections(PendingTradeResolutionRequest request) {
        Map<String, Object> corrections = new LinkedHashMap<>();
        if (request.quantity() != null) {
            corrections.put("quantity", request.quantity());
        }
        if (request.price() != null) {
            corrections.put("price", request.price());
        }
        if (request.corporateActionId() != null && !request.corporateActionId().isBlank()) {
            corrections.put("corporateActionId", request.corporateActionId());
        }
        return corrections.isEmpty() ? null : TJsonMapper.writeValueAsString(corrections);
    }

    private static void applyNonRecording(
            PendingTradeEntity row, String resolvedBy, PendingTradeResolution resolution, String note) {
        row.setStatus(resolution == PendingTradeResolution.NOT_A_TRADE
                ? PendingTradeStatus.NOT_A_TRADE : PendingTradeStatus.SAME_TRADE);
        row.setResolution(resolution);
        row.setResolvedBy(resolvedBy);
        row.setResolvedAt(LocalDateTime.now(ZoneOffset.UTC));
        row.setResolutionNote(note);
    }
}
