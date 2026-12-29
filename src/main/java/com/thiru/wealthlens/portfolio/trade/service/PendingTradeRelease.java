package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.service.OpeningBackfill;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.importing.service.BrokerCreditImport;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasesRegistered;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PendingAnswerRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.PendingAnswerRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeFailure;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeReleaseResponse;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService.HeldTradeAttempt;
import com.thiru.wealthlens.portfolio.trade.service.intake.InsideTenderWindow;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Resolves a single pending trade or a group (whole or not at all), applies {@code RECORD_CORRECTED} overrides, and releases
 * waiting rows in execution order (W-540b2, R4, R5). Sits outside {@link PortfolioService}'s transactions so each recorded row
 * commits in its own transaction.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class PendingTradeRelease {

    private final PendingTradeService pendingTradeService;
    private final HeldTradeService heldTradeService;
    private final TradeCollisionRetry tradeCollisionRetry;
    private final CorporateActionRepository corporateActionRepository;
    private final CorporateActionLegRepository corporateActionLegRepository;
    private final InstrumentAliasService instrumentAliasService;
    private final StockRenameService stockRenameService;
    private final OpeningBackfill openingBackfill;
    private final BrokerCreditImport brokerCreditImport;

    public PendingTradeResolutionResponse resolve(UserMail userMail, String id, PendingTradeResolutionRequest request) {
        pendingTradeService.validateRequest(request, false);
        PendingTradeEntity row = pendingTradeService.findOwned(userMail, id);
        if (pendingTradeService.isAlreadyResolvedAs(row, request.resolution())) {
            return new PendingTradeResolutionResponse(row.getId(), row.getGroupId(), row.getStatus(), row.getResolution(),
                    true, 0, "Pending trade " + row.getId() + " was already resolved as " + row.getResolution(), List.of(), List.of(), List.of());
        }
        pendingTradeService.requireNotBlockedBehindEarlier(row);

        if (request.resolution() == PendingTradeResolution.TENDER) {
            return tender(userMail, withItsOpenGroup(userMail, row), request);
        }

        if (request.resolution() == PendingTradeResolution.KEEP_RESIDUAL_OPENING) {
            return keepResidualOpening(userMail, row, request);
        }

        if (isNonRecording(request.resolution())) {
            PendingTradeEntity saved = pendingTradeService.resolveNonRecording(
                    id, userMail.getEmail(), request.resolution(), request.note());
            ReleaseOutcome released = releaseWaiting(userMail, saved);
            return new PendingTradeResolutionResponse(saved.getId(), saved.getGroupId(), saved.getStatus(),
                    saved.getResolution(), false, released.recorded().size(),
                    capitalized(HeldTradeService.describe(saved)) + " resolved as " + saved.getResolution() + released.summary(),
                    pendingTradeService.asStored(userMail, released.recorded()), pendingTradeService.asStored(userMail, released.stillWaiting()),
                released.failures());
        }

        if (row.getReasonCode() == PendingReasonCode.UNKNOWN_INSTRUMENT && row.getInstrumentKind() != null) {
            throw PendingAnswerRefusal.of(Reason.STOCK_NOT_KNOWN, "Pending trade " + row.getId() + " names an unknown " + row.getInstrumentKind()
                    + " \"" + row.getStockCode() + "\"; confirm its instrument at " + InstrumentAliasService.CONFIRMATION_ROUTE
                    + " first, or answer NOT_A_TRADE");
        }

        CorporateActionEntity action = resolveCorporateAction(request.corporateActionId());
        recordRow(userMail, row, request, action);
        ReleaseOutcome released = releaseWaiting(userMail, row);
        return new PendingTradeResolutionResponse(row.getId(), row.getGroupId(), PendingTradeStatus.RECORDED,
                request.resolution(), false, released.recorded().size(),
                capitalized(HeldTradeService.describe(row)) + " recorded (" + request.resolution() + ")" + released.summary(),
                pendingTradeService.asStored(userMail, released.recorded()), pendingTradeService.asStored(userMail, released.stillWaiting()),
                released.failures());
    }

    public PendingTradeResolutionResponse resolveGroup(UserMail userMail, String groupId, PendingTradeResolutionRequest request) {
        List<PendingTradeEntity> rows = pendingTradeService.findGroup(userMail, groupId);
        pendingTradeService.validateRequest(request, rows.size() > 1);

        boolean allResolvedSame = rows.stream()
                .allMatch(row -> row.getStatus() != PendingTradeStatus.PENDING && row.getResolution() == request.resolution());
        if (allResolvedSame) {
            return new PendingTradeResolutionResponse(null, groupId, rows.getFirst().getStatus(), request.resolution(),
                    true, 0, "Pending trade group " + groupId + " was already resolved as " + request.resolution(), List.of(), List.of(), List.of());
        }
        boolean anyResolved = rows.stream().anyMatch(row -> row.getStatus() != PendingTradeStatus.PENDING);
        if (anyResolved) {
            throw PendingAnswerRefusal.of(Reason.ALREADY_ANSWERED, "Pending trade group " + groupId
                    + " already contains resolved rows and cannot be resolved as " + request.resolution());
        }

        if (request.resolution() == PendingTradeResolution.TENDER) {
            return tender(userMail, rows, request);
        }

        if (request.resolution() == PendingTradeResolution.KEEP_RESIDUAL_OPENING) {
            throw PendingAnswerRefusal.of(Reason.NOT_BEFORE_THE_OPENING,
                    "KEEP_RESIDUAL_OPENING is answered on a single BEFORE_OPENING pending trade");
        }

        if (isNonRecording(request.resolution())) {
            List<PendingTradeEntity> saved = pendingTradeService.resolveGroupNonRecording(
                    rows, userMail.getEmail(), request.resolution(), request.note());
            ReleaseOutcome released = releaseWaitingForDistinctKeys(userMail, saved);
            PendingTradeStatus finalStatus = saved.getFirst().getStatus();
            return new PendingTradeResolutionResponse(null, groupId, finalStatus, request.resolution(), false, released.recorded().size(),
                    "Group " + groupId + " (" + saved.size() + " rows) resolved as " + request.resolution()
                            + "; " + released.recorded().size() + " waiting rows recorded", pendingTradeService.asStored(userMail, released.recorded()), pendingTradeService.asStored(userMail, released.stillWaiting()),
                released.failures());
        }

        CorporateActionEntity action = resolveCorporateAction(request.corporateActionId());
        for (PendingTradeEntity row : rows) {
            recordRow(userMail, row, request, action);
        }
        ReleaseOutcome released = releaseWaitingForDistinctKeys(userMail, rows);
        return new PendingTradeResolutionResponse(null, groupId, PendingTradeStatus.RECORDED, request.resolution(),
                false, released.recorded().size(), "Group " + groupId + " (" + rows.size() + " rows) recorded (" + request.resolution()
                        + "); " + released.recorded().size() + " waiting rows recorded", pendingTradeService.asStored(userMail, released.recorded()), pendingTradeService.asStored(userMail, released.stillWaiting()),
                released.failures());
    }

    public PendingTradeReleaseResponse releaseAll(UserMail userMail) {
        List<PendingTradeEntity> rows = pendingTradeService.openRows(userMail);
        List<String> recorded = openingBackfill.check(userMail, rows);
        ReleaseResult result = releaseRows(userMail, rows, recorded);
        List<String> waiting = Stream.concat(result.stillPending().stream(), result.failed().keySet().stream()).toList();
        String message = "Release complete: " + result.recorded().size() + " recorded, "
                + result.stillPending().size() + " still pending, " + result.failed().size() + " failed";
        Map<String, String> failed = new LinkedHashMap<>();
        result.failed().values().forEach(failure -> failed.put(failure.id(), failure.message()));
        return new PendingTradeReleaseResponse(result.recorded(), result.stillPending(), failed, message,
                pendingTradeService.asStored(userMail, result.recorded()), pendingTradeService.asStored(userMail, waiting),
                List.copyOf(result.failed().values()));
    }

    public int checkOpeningsAfterImport(UserMail user, BrokerName broker, String holderId) {
        return openingBackfill.check(user, pendingTradeService.openRows(user).stream()
                .filter(row -> row.getBrokerName() == broker && holderId.equals(row.getAccountHolderId())).toList()).size();
    }

    public record OpeningVoided(HoldingKey key) {
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void releaseAfterOpeningVoided(OpeningVoided opening) {
        List<PendingTradeEntity> rows = pendingTradeService.openRows(opening.key()).stream()
                .filter(OpeningBackfill::isCheckpointRow).toList();
        if (!rows.isEmpty()) {
            releaseRows(UserMail.from(opening.key().email()), rows);
        }
    }

    public record SharesArrived(HoldingKey key) {
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void releaseAfterSharesArrived(SharesArrived arrival) {
        List<PendingTradeEntity> rows = pendingTradeService.openRows(arrival.key()).stream()
                .filter(PendingTradeRelease::canRetryAfterCoverage)
                .toList();
        if (rows.stream().anyMatch(row -> row.getReasonCode() == PendingReasonCode.EXCEEDS_HOLDING)) {
            releaseRows(UserMail.from(arrival.key().email()), rows);
        }
    }

    public record CoverageGapClosed(String email, BrokerName broker, String holderId) {
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void releaseAfterCoverageGapClosed(CoverageGapClosed gap) {
        UserMail user = UserMail.from(gap.email());
        List<PendingTradeEntity> rows = pendingTradeService.openRows(user).stream()
                .filter(row -> row.getBrokerName() == gap.broker() && gap.holderId().equals(row.getAccountHolderId()))
                .filter(PendingTradeRelease::canRetryAfterCoverage)
                .toList();
        if (!rows.isEmpty()) {
            releaseRows(user, rows);
        }
    }

    private static boolean canRetryAfterCoverage(PendingTradeEntity row) {
        return row.getReasonCode() == PendingReasonCode.EXCEEDS_HOLDING
                || row.getReasonCode() == PendingReasonCode.WAITING_BEHIND;
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void releaseAfterAliasesRegistered(InstrumentAliasesRegistered registered) {
        List<PendingTradeEntity> rows = pendingTradeService.openUnknownInstruments();
        Map<String, List<PendingTradeEntity>> byUser = new LinkedHashMap<>();
        for (PendingTradeEntity row : rows) {
            byUser.computeIfAbsent(row.getEmail(), ignored -> new ArrayList<>()).add(row);
        }
        byUser.forEach((email, userRows) -> releaseRows(UserMail.from(email), userRows));
    }

    private record ReleaseResult(List<String> recorded, List<String> stillPending, Map<String, PendingTradeFailure> failed) {
    }

    private void releaseRows(UserMail userMail, List<PendingTradeEntity> rows) {
        releaseRows(userMail, rows, List.of());
    }

    private ReleaseResult releaseRows(UserMail userMail, List<PendingTradeEntity> rows, List<String> checkpointTrades) {
        List<String> recorded = new ArrayList<>(checkpointTrades);
        Set<String> retired = Set.copyOf(checkpointTrades);
        List<String> stillPending = new ArrayList<>();
        Map<String, PendingTradeFailure> failed = new LinkedHashMap<>();

        Set<HoldingKey> shortKeys = new LinkedHashSet<>();
        for (PendingTradeEntity row : rows) {
            if (retired.contains(row.getId())) {
                continue;
            }
            if (!readyToRetry(row, shortKeys)) {
                addStillPending(stillPending, failed, row.getId());
                continue;
            }
            boolean resolvedInstrument = row.getReasonCode() == PendingReasonCode.UNKNOWN_INSTRUMENT;
            if (resolvedInstrument && !applyResolvedInstrument(row, shortKeys)) {
                stillPending.add(row.getId());
                continue;
            }
            if (!isUnblocked(row) || (resolvedInstrument && isHeldAsBuyback(row)) || isResembledOnRelease(userMail, row)) {
                stillPending.add(row.getId());
                continue;
            }
            attemptRelease(userMail, row, resolvedInstrument, recorded, stillPending, failed, shortKeys);
        }
        return new ReleaseResult(recorded, stillPending, failed);
    }

    private boolean readyToRetry(PendingTradeEntity row, Set<HoldingKey> shortKeys) {
        return !shortKeys.contains(HoldingKey.of(row)) && (OpeningBackfill.isCheckpointRow(row)
                ? !openingBackfill.stillBeforeOpening(row) : canRetry(row.getReasonCode()));
    }

    private static void addStillPending(List<String> stillPending, Map<String, PendingTradeFailure> failed, String id) {
        if (!stillPending.contains(id) && !failed.containsKey(id)) {
            stillPending.add(id);
        }
    }

    /** Resolves the row's instrument once; a row resolved on an earlier release that stopped before recording is retried as it is. */
    private boolean applyResolvedInstrument(PendingTradeEntity row, Set<HoldingKey> shortKeys) {
        if (row.getInstrumentKind() == null) {
            return true;
        }
        Optional<String> resolvedCode = resolveUnknownInstrument(row);
        if (resolvedCode.isEmpty() || shortKeys.contains(new HoldingKey(
                row.getEmail(), resolvedCode.get(), row.getBrokerName(), row.getAccountHolderId()))) {
            return false;
        }
        heldTradeService.resolveInstrument(row, resolvedCode.get());
        return true;
    }

    private boolean isUnblocked(PendingTradeEntity row) {
        try {
            pendingTradeService.requireNotBlockedBehindEarlier(row);
            return true;
        } catch (BadRequestException blocked) {
            return false;
        }
    }

    /** A sale held for its unknown stock met no buyback check at import, so it meets it here, before it could be a market sale. */
    private boolean isHeldAsBuyback(PendingTradeEntity row) {
        if (row.getTransactionType() != TransactionType.SELL) {
            return false;
        }
        Optional<CorporateActionEntity> tender = corporateActionRepository
                .findByStockCodeAndTypeIn(row.getStockCode(), CorporateActionType.TENDER_ACTIONS).stream()
                .filter(action -> InsideTenderWindow.windowCovers(action, row.getTransactionDate())).findFirst();
        if (tender.isPresent()) {
            heldTradeService.holdInsideTenderWindowOnRelease(row.getId(), tender.get());
            return true;
        }
        if (row.getSettlement() == TradeSettlement.BUYBACK) {
            heldTradeService.holdBuybackWithoutEvent(row);
            return true;
        }
        return false;
    }

    /** A credit is matched against trades entered by hand where it is recorded, on any date. */
    private boolean isResembledOnRelease(UserMail userMail, PendingTradeEntity row) {
        if (row.getMovementReason() != null) {
            return false;
        }
        Optional<TransactionEntity> resembled = heldTradeService.resembled(userMail, row);
        resembled.ifPresent(found -> heldTradeService.holdOnRelease(row.getId(), found));
        return resembled.isPresent();
    }

    private void attemptRelease(UserMail userMail, PendingTradeEntity row, boolean resolvedInstrument,
                                List<String> recorded, List<String> stillPending, Map<String, PendingTradeFailure> failed,
                                Set<HoldingKey> shortKeys) {
        try {
            if (resolvedInstrument) {
                stockRenameService.requireCurrentCode(row.getStockCode());
            }
            HeldTradeAttempt attempt = recordUnchanged(userMail, row);
            if (attempt.shortfall().isPresent()) {
                stillPending.add(row.getId());
                shortKeys.add(HoldingKey.of(row));
            } else if (attempt.recorded()) {
                recorded.add(row.getId());
            }
        } catch (IllegalArgumentException refused) {
            heldTradeService.holdRefused(row.getId(), refused.getMessage());
            failed.put(row.getId(), PendingTradeFailure.of(row.getId(), refused));
        }
    }

    private Optional<String> resolveUnknownInstrument(PendingTradeEntity row) {
        return instrumentAliasService.stockCodeOf(row.getInstrumentKind(), row.getBrokerName(), row.getStockCode());
    }

    private static boolean canRetry(PendingReasonCode reason) {
        return reason == PendingReasonCode.WAITING_BEHIND || reason == PendingReasonCode.AWAITING_CORPORATE_ACTION
                || reason == PendingReasonCode.EXCEEDS_HOLDING || reason == PendingReasonCode.UNKNOWN_INSTRUMENT;
    }

    private PendingTradeResolutionResponse keepResidualOpening(UserMail userMail, PendingTradeEntity row,
                                                               PendingTradeResolutionRequest request) {
        if (!OpeningBackfill.isCheckpointRow(row)) {
            throw PendingAnswerRefusal.of(Reason.NOT_BEFORE_THE_OPENING,
                    "KEEP_RESIDUAL_OPENING is only accepted on a BEFORE_OPENING pending trade");
        }
        List<String> recorded = openingBackfill.keepResidual(userMail, row, request.note());
        ReleaseOutcome released = releaseWaiting(userMail, row);
        List<String> others = Stream.concat(recorded.stream().filter(id -> !id.equals(row.getId())), released.recorded().stream()).distinct().toList();
        return new PendingTradeResolutionResponse(row.getId(), row.getGroupId(), PendingTradeStatus.RECORDED,
                PendingTradeResolution.KEEP_RESIDUAL_OPENING, false, others.size(),
                capitalized(HeldTradeService.describe(row)) + " recorded with residual opening" + released.summary(),
                pendingTradeService.asStored(userMail, others), pendingTradeService.asStored(userMail, released.stillWaiting()),
                released.failures());
    }

    /** The row and the rows still open in its group: a tender answered on the sale alone closes its pair too (W-540f3). */
    private List<PendingTradeEntity> withItsOpenGroup(UserMail userMail, PendingTradeEntity row) {
        if (row.getGroupId() == null) {
            return List.of(row);
        }
        return pendingTradeService.findGroup(userMail, row.getGroupId()).stream()
                .filter(member -> member.getStatus() == PendingTradeStatus.PENDING)
                .toList();
    }

    /**
     * Resolves a group holding a sale inside a buyback's window (W-540f2): the sale is recorded at the action's offer price on the
     * window's settlement date for the accepted quantity, every other row resolves {@code NOT_A_TRADE}, and the rows that waited
     * behind them are recorded (W-540f3).
     */
    private PendingTradeResolutionResponse tender(UserMail userMail, List<PendingTradeEntity> rows,
                                                  PendingTradeResolutionRequest request) {
        PendingTradeEntity sale = rows.stream().filter(row -> row.getTransactionType() == TransactionType.SELL).findFirst()
                .orElseThrow(() -> PendingAnswerRefusal.of(Reason.NO_SALE_TENDERED,
                        "A TENDER resolution needs a sale row in the group"));
        CorporateActionEntity action = tenderAction(sale);
        double accepted = request.acceptedQuantity();
        if (accepted > sale.getQuantity()) {
            throw PendingAnswerRefusal.moreThanTendered(sale.getQuantity(),
                    "Accepted quantity " + accepted + " exceeds the tendered sale of " + sale.getQuantity()
                    + " " + sale.getStockCode());
        }
        if (accepted > 0) {
            recordTenderSale(userMail, sale, action, accepted);
        } else {
            pendingTradeService.resolveNonRecording(sale.getId(), userMail.getEmail(), PendingTradeResolution.NOT_A_TRADE,
                    request.note());
        }
        for (PendingTradeEntity row : rows) {
            if (!row.getId().equals(sale.getId())) {
                pendingTradeService.resolveNonRecording(row.getId(), userMail.getEmail(), PendingTradeResolution.NOT_A_TRADE,
                        request.note());
            }
        }
        ReleaseOutcome released = releaseWaiting(userMail, sale);
        String message = "Tender accepted " + accepted + " of " + sale.getQuantity() + " " + sale.getStockCode()
                + " at " + offerPrice(action) + released.summary();
        return new PendingTradeResolutionResponse(sale.getId(), sale.getGroupId(),
                accepted > 0 ? PendingTradeStatus.RECORDED : PendingTradeStatus.NOT_A_TRADE,
                PendingTradeResolution.TENDER, false, released.recorded().size(), message,
                pendingTradeService.asStored(userMail, released.recorded()), pendingTradeService.asStored(userMail, released.stillWaiting()),
                released.failures());
    }

    /** The buyback whose window holds the sale's day; refused by name when there is none (W-540f2). */
    private CorporateActionEntity tenderAction(PendingTradeEntity sale) {
        return corporateActionRepository.findByStockCodeAndTypeIn(sale.getStockCode(), CorporateActionType.TENDER_ACTIONS).stream()
                .filter(action -> action.getWindowOpens() != null && action.getWindowSettles() != null)
                .filter(action -> !sale.getTransactionDate().isBefore(action.getWindowOpens())
                        && !sale.getTransactionDate().isAfter(action.getWindowSettles()))
                .findFirst()
                .orElseThrow(() -> PendingAnswerRefusal.of(Reason.NOT_IN_A_BUYBACK, "Pending trade " + sale.getId()
                        + " is not inside a buyback's window; TENDER does not apply"));
    }

    /** The action's offer price: its {@code CASH_PER_UNIT} leg, or its {@code actionPrice} (W-540f2); refused when neither holds one. */
    private double offerPrice(CorporateActionEntity action) {
        return corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc(action.getId()).stream()
                .filter(leg -> leg.getKind() == CorporateActionLegKind.CASH_PER_UNIT && leg.getCashPerUnit() != null)
                .map(leg -> leg.getCashPerUnit().doubleValue())
                .findFirst()
                .orElseGet(() -> parseOfferPrice(action));
    }

    private static double parseOfferPrice(CorporateActionEntity action) {
        if (action.getActionPrice() == null || action.getActionPrice().isBlank()) {
            throw PendingAnswerRefusal.of(Reason.BUYBACK_PRICE_MISSING, "The buyback " + action.getId() + " of " + action.getStockCode()
                    + " has no offer price (a CASH_PER_UNIT leg or actionPrice); add it before answering");
        }
        try {
            return Double.parseDouble(action.getActionPrice());
        } catch (NumberFormatException notANumber) {
            throw PendingAnswerRefusal.of(Reason.BUYBACK_PRICE_MISSING,
                    "The buyback " + action.getId() + " has an actionPrice '" + action.getActionPrice()
                    + "' that is not a number; correct it before answering");
        }
    }

    private void recordTenderSale(UserMail userMail, PendingTradeEntity sale, CorporateActionEntity action, double accepted) {
        AssetRequest assetRequest = HeldTradeService.asRequest(sale);
        assetRequest.setQuantity(accepted);
        assetRequest.setPrice(offerPrice(action));
        assetRequest.setTransactionDate(action.getWindowSettles());
        assetRequest.setCorporateActionType(CorporateActionType.BUYBACK);
        assetRequest.setCorporateAction(action);
        recordResolution(userMail, sale, assetRequest, PendingTradeResolution.TENDER, "Tender accepted " + accepted, null);
    }

    private CorporateActionEntity resolveCorporateAction(String corporateActionId) {
        if (corporateActionId == null || corporateActionId.isBlank()) {
            return null;
        }
        return corporateActionRepository.findById(corporateActionId)
                .orElseThrow(() -> PendingAnswerRefusal.of(Reason.EVENT_NOT_ON_FILE, "Corporate action " + corporateActionId + " not found"));
    }

    private void recordRow(UserMail userMail, PendingTradeEntity row, PendingTradeResolutionRequest request,
                           CorporateActionEntity action) {
        if (row.getMovementReason() != null) {
            recordCredit(userMail, row, request);
            return;
        }
        if (row.getReasonCode() == PendingReasonCode.UNKNOWN_INSTRUMENT && row.getSettlement() == TradeSettlement.BUYBACK) {
            throw pendingRefusal(row, Reason.BUYBACK_NOT_ON_FILE,
                    "it is a buyback, so it is not recorded as a market sale; record the company's buyback and release"
                    + " it, or answer NOT_A_TRADE");
        }
        AssetRequest assetRequest = HeldTradeService.asRequest(row);
        if (request.quantity() != null) {
            assetRequest.setQuantity(request.quantity());
        }
        if (request.price() != null) {
            assetRequest.setPrice(request.price());
        }
        if (action != null) {
            assetRequest.setCorporateActionType(action.getType());
            assetRequest.setCorporateAction(action);
        }
        recordResolution(userMail, row, assetRequest, request.resolution(), request.note(),
                PendingTradeService.serializeCorrections(request));
    }

    private void recordResolution(UserMail userMail, PendingTradeEntity row, AssetRequest request,
                                  PendingTradeResolution resolution, String note, String correctionsJson) {
        HeldTradeAttempt attempt;
        try {
            attempt = tradeCollisionRetry.recordPendingTrade(userMail, row, request, resolution, note, correctionsJson);
        } catch (IllegalArgumentException refused) {
            throw pendingRefusal(row, refused);
        }
        if (attempt.shortfall().isPresent()) {
            throw pendingRefusal(row, Reason.SALE_SHORT_OF_SHARES, attempt.answer());
        }
        if (!attempt.recorded()) {
            throw new BadRequestException(attempt.answer());
        }
    }

    private static BadRequestException pendingRefusal(PendingTradeEntity row, Reason reason, String detail) {
        return PendingAnswerRefusal.of(reason, notRecorded(row, detail));
    }

    private static String notRecorded(PendingTradeEntity row, String detail) {
        return capitalized(HeldTradeService.describe(row)) + " not recorded: " + detail + "; it stays pending";
    }

    /** The refusal in the row's words, still carrying the facts it rests on. */
    private static BadRequestException pendingRefusal(PendingTradeEntity row, IllegalArgumentException refused) {
        return ExplainedRefusalException.reworded(refused, notRecorded(row, refused.getMessage()));
    }

    private void recordCredit(UserMail userMail, PendingTradeEntity row, PendingTradeResolutionRequest request) {
        if (request.resolution() != PendingTradeResolution.RECORD) {
            throw pendingRefusal(row, Reason.CREDIT_TAKEN_AS_STATED,
                    "shares credited without a trade are recorded as the file states them; answer RECORD or NOT_A_TRADE");
        }
        try {
            recordUnchanged(userMail, row);
        } catch (IllegalArgumentException refused) {
            throw pendingRefusal(row, refused);
        }
    }

    private HeldTradeAttempt recordUnchanged(UserMail userMail, PendingTradeEntity row) {
        if (row.getMovementReason() != null) {
            return tradeCollisionRetry.attempt(() -> brokerCreditImport.recordHeld(userMail, row));
        }
        AssetRequest assetRequest = HeldTradeService.asRequest(row);
        HeldTradeAttempt attempt = tradeCollisionRetry.recordHeldTrade(userMail, row, assetRequest);
        attempt.shortfall().ifPresent(shortage -> heldTradeService.restateExceedingSale(row, shortage));
        return attempt;
    }

    private ReleaseOutcome releaseWaiting(UserMail userMail, PendingTradeEntity anchor) {
        List<PendingTradeEntity> waiting = heldTradeService.waitingBehind(anchor);
        List<String> recorded = new ArrayList<>();
        List<PendingTradeFailure> failures = new ArrayList<>();
        Optional<String> stopped = recordUntilHeld(userMail, waiting, recorded, failures);
        log.info("Pending trade resolved; {} waiting rows recorded", recorded.size());
        List<String> stillWaiting = waiting.stream().map(PendingTradeEntity::getId).filter(id -> !recorded.contains(id)).toList();
        return new ReleaseOutcome(recorded, stillWaiting,
                "; " + recorded.size() + " waiting rows recorded" + stopped.map(why -> "; " + why).orElse(""), failures);
    }

    /** Records the waiting rows in order until one is held, since those after it wait behind it; the sentence says why that one was. */
    private Optional<String> recordUntilHeld(UserMail userMail, List<PendingTradeEntity> waitingRows, List<String> recorded,
                                             List<PendingTradeFailure> failures) {
        for (PendingTradeEntity waiting : waitingRows) {
            Optional<TransactionEntity> resembled = heldTradeService.resembled(userMail, waiting);
            if (resembled.isPresent()) {
                return Optional.of(heldTradeService.holdOnRelease(waiting.getId(), resembled.get()));
            }
            try {
                HeldTradeAttempt attempt = recordUnchanged(userMail, waiting);
                if (attempt.shortfall().isPresent()) {
                    return Optional.of(HeldTradeService.describe(waiting) + " is held: " + attempt.answer());
                }
                if (attempt.recorded()) {
                    recorded.add(waiting.getId());
                }
            } catch (IllegalArgumentException refused) {
                failures.add(PendingTradeFailure.of(waiting.getId(), refused));
                return Optional.of(heldTradeService.holdRefused(waiting.getId(), refused.getMessage()));
            }
        }
        return Optional.empty();
    }

    private ReleaseOutcome releaseWaitingForDistinctKeys(UserMail userMail, List<PendingTradeEntity> rows) {
        Set<String> seenKeys = new LinkedHashSet<>();
        List<String> recorded = new ArrayList<>();
        List<String> stillWaiting = new ArrayList<>();
        List<PendingTradeFailure> failures = new ArrayList<>();
        for (PendingTradeEntity row : rows) {
            String key = row.getStockCode() + "|" + row.getBrokerName() + "|" + row.getAccountHolderId();
            if (seenKeys.add(key)) {
                ReleaseOutcome released = releaseWaiting(userMail, row);
                recorded.addAll(released.recorded());
                stillWaiting.addAll(released.stillWaiting());
                failures.addAll(released.failures());
            }
        }
        return new ReleaseOutcome(recorded, stillWaiting, "", failures);
    }

    private static boolean isNonRecording(PendingTradeResolution resolution) {
        return resolution == PendingTradeResolution.NOT_A_TRADE || resolution == PendingTradeResolution.SAME_TRADE;
    }

    private static String capitalized(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private record ReleaseOutcome(List<String> recorded, List<String> stillWaiting, String summary, List<PendingTradeFailure> failures) {
    }
}
