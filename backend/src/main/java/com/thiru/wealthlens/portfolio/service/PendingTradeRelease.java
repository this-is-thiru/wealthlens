package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.PendingTradeReleaseResponse;
import com.thiru.wealthlens.portfolio.dto.PendingTradeResolutionRequest;
import com.thiru.wealthlens.portfolio.dto.PendingTradeResolutionResponse;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;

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
    private final RoundedUnitsSale roundedUnitsSale;
    private final CorporateActionRepository corporateActionRepository;
    private final CorporateActionLegRepository corporateActionLegRepository;

    public PendingTradeResolutionResponse resolve(UserMail userMail, String id, PendingTradeResolutionRequest request) {
        pendingTradeService.validateRequest(request, false);
        PendingTradeEntity row = pendingTradeService.findOwned(userMail, id);
        if (pendingTradeService.isAlreadyResolvedAs(row, request.resolution())) {
            return new PendingTradeResolutionResponse(row.getId(), row.getGroupId(), row.getStatus(), row.getResolution(),
                    true, 0, "Pending trade " + row.getId() + " was already resolved as " + row.getResolution());
        }
        pendingTradeService.requireNotBlockedBehindEarlier(row);

        if (request.resolution() == PendingTradeResolution.TENDER) {
            return tender(userMail, List.of(row), request);
        }

        if (isNonRecording(request.resolution())) {
            PendingTradeEntity saved = pendingTradeService.resolveNonRecording(
                    id, userMail.getEmail(), request.resolution(), request.note());
            ReleaseOutcome released = releaseWaiting(userMail, saved);
            return new PendingTradeResolutionResponse(saved.getId(), saved.getGroupId(), saved.getStatus(),
                    saved.getResolution(), false, released.recorded(),
                    capitalized(HeldTradeService.describe(saved)) + " resolved as " + saved.getResolution() + released.summary());
        }

        CorporateActionEntity action = resolveCorporateAction(request.corporateActionId());
        recordRow(userMail, row, request, action);
        ReleaseOutcome released = releaseWaiting(userMail, row);
        return new PendingTradeResolutionResponse(row.getId(), row.getGroupId(), PendingTradeStatus.RECORDED,
                request.resolution(), false, released.recorded(),
                capitalized(HeldTradeService.describe(row)) + " recorded (" + request.resolution() + ")" + released.summary());
    }

    public PendingTradeResolutionResponse resolveGroup(UserMail userMail, String groupId, PendingTradeResolutionRequest request) {
        List<PendingTradeEntity> rows = pendingTradeService.findGroup(userMail, groupId);
        pendingTradeService.validateRequest(request, rows.size() > 1);

        boolean allResolvedSame = rows.stream()
                .allMatch(row -> row.getStatus() != PendingTradeStatus.PENDING && row.getResolution() == request.resolution());
        if (allResolvedSame) {
            return new PendingTradeResolutionResponse(null, groupId, rows.getFirst().getStatus(), request.resolution(),
                    true, 0, "Pending trade group " + groupId + " was already resolved as " + request.resolution());
        }
        boolean anyResolved = rows.stream().anyMatch(row -> row.getStatus() != PendingTradeStatus.PENDING);
        if (anyResolved) {
            throw new BadRequestException("Pending trade group " + groupId
                    + " already contains resolved rows and cannot be resolved as " + request.resolution());
        }

        if (request.resolution() == PendingTradeResolution.TENDER) {
            return tender(userMail, rows, request);
        }

        if (isNonRecording(request.resolution())) {
            List<PendingTradeEntity> saved = pendingTradeService.resolveGroupNonRecording(
                    rows, userMail.getEmail(), request.resolution(), request.note());
            int released = releaseWaitingForDistinctKeys(userMail, saved);
            PendingTradeStatus finalStatus = saved.getFirst().getStatus();
            return new PendingTradeResolutionResponse(null, groupId, finalStatus, request.resolution(), false, released,
                    "Group " + groupId + " (" + saved.size() + " rows) resolved as " + request.resolution()
                            + "; " + released + " waiting rows recorded");
        }

        CorporateActionEntity action = resolveCorporateAction(request.corporateActionId());
        for (PendingTradeEntity row : rows) {
            recordRow(userMail, row, request, action);
        }
        int released = releaseWaitingForDistinctKeys(userMail, rows);
        return new PendingTradeResolutionResponse(null, groupId, PendingTradeStatus.RECORDED, request.resolution(),
                false, released, "Group " + groupId + " (" + rows.size() + " rows) recorded (" + request.resolution()
                        + "); " + released + " waiting rows recorded");
    }

    public PendingTradeReleaseResponse releaseAll(UserMail userMail) {
        List<String> recorded = new ArrayList<>();
        List<String> stillPending = new ArrayList<>();
        Map<String, String> failed = new LinkedHashMap<>();

        for (PendingTradeEntity row : pendingTradeService.openRows(userMail)) {
            if (row.getReasonCode() != PendingReasonCode.WAITING_BEHIND
                    && row.getReasonCode() != PendingReasonCode.AWAITING_CORPORATE_ACTION) {
                if (!stillPending.contains(row.getId()) && !failed.containsKey(row.getId())) {
                    stillPending.add(row.getId());
                }
                continue;
            }
            try {
                pendingTradeService.requireNotBlockedBehindEarlier(row);
            } catch (BadRequestException blocked) {
                stillPending.add(row.getId());
                continue;
            }
            Optional<TransactionEntity> resembled = heldTradeService.resembled(userMail, row);
            if (resembled.isPresent()) {
                heldTradeService.holdOnRelease(row.getId(), resembled.get());
                stillPending.add(row.getId());
                continue;
            }
            try {
                recordUnchanged(userMail, row);
                recorded.add(row.getId());
            } catch (IllegalArgumentException refused) {
                heldTradeService.holdRefused(row.getId(), refused.getMessage());
                failed.put(row.getId(), refused.getMessage());
            }
        }
        String message = "Release complete: " + recorded.size() + " recorded, "
                + stillPending.size() + " still pending, " + failed.size() + " failed";
        return new PendingTradeReleaseResponse(recorded, stillPending, failed, message);
    }

    /**
     * Resolves a group holding a sale inside a buyback's window (W-540f2): the sale is recorded at the action's offer price on the
     * window's settlement date for the accepted quantity, and every other row resolves {@code NOT_A_TRADE}.
     */
    private PendingTradeResolutionResponse tender(UserMail userMail, List<PendingTradeEntity> rows,
                                                  PendingTradeResolutionRequest request) {
        PendingTradeEntity sale = rows.stream().filter(row -> row.getTransactionType() == TransactionType.SELL).findFirst()
                .orElseThrow(() -> new BadRequestException("A TENDER resolution needs a sale row in the group"));
        CorporateActionEntity action = tenderAction(sale);
        double accepted = request.acceptedQuantity();
        if (accepted > sale.getQuantity()) {
            throw new BadRequestException("Accepted quantity " + accepted + " exceeds the tendered sale of " + sale.getQuantity()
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
        String message = "Tender accepted " + accepted + " of " + sale.getQuantity() + " " + sale.getStockCode()
                + " at " + offerPrice(action);
        return new PendingTradeResolutionResponse(sale.getId(), sale.getGroupId(),
                accepted > 0 ? PendingTradeStatus.RECORDED : PendingTradeStatus.NOT_A_TRADE,
                PendingTradeResolution.TENDER, false, 0, message);
    }

    /** The buyback whose window holds the sale's day; refused by name when there is none (W-540f2). */
    private CorporateActionEntity tenderAction(PendingTradeEntity sale) {
        return corporateActionRepository.findByStockCodeAndTypeIn(sale.getStockCode(), CorporateActionType.TENDER_ACTIONS).stream()
                .filter(action -> action.getWindowOpens() != null && action.getWindowSettles() != null)
                .filter(action -> !sale.getTransactionDate().isBefore(action.getWindowOpens())
                        && !sale.getTransactionDate().isAfter(action.getWindowSettles()))
                .findFirst()
                .orElseThrow(() -> new BadRequestException("Pending trade " + sale.getId()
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
            throw new BadRequestException("The buyback " + action.getId() + " of " + action.getStockCode()
                    + " has no offer price (a CASH_PER_UNIT leg or actionPrice); add it before answering");
        }
        try {
            return Double.parseDouble(action.getActionPrice());
        } catch (NumberFormatException notANumber) {
            throw new BadRequestException("The buyback " + action.getId() + " has an actionPrice '" + action.getActionPrice()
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
        roundedUnitsSale.sellWhatIsHeldWhenRoundingExplainsTheExcess(userMail, assetRequest, sale.getUnitDecimals(), sale.getFileRow());
        try {
            tradeCollisionRetry.recordPendingTrade(userMail, sale.getId(), assetRequest, PendingTradeResolution.TENDER,
                    "Tender accepted " + accepted, null);
        } catch (IllegalArgumentException refused) {
            throw new BadRequestException(capitalized(HeldTradeService.describe(sale)) + " not recorded: " + refused.getMessage()
                    + "; it stays pending");
        }
    }

    private CorporateActionEntity resolveCorporateAction(String corporateActionId) {
        if (corporateActionId == null || corporateActionId.isBlank()) {
            return null;
        }
        return corporateActionRepository.findById(corporateActionId)
                .orElseThrow(() -> new BadRequestException("Corporate action " + corporateActionId + " not found"));
    }

    private void recordRow(UserMail userMail, PendingTradeEntity row, PendingTradeResolutionRequest request,
                           CorporateActionEntity action) {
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
        roundedUnitsSale.sellWhatIsHeldWhenRoundingExplainsTheExcess(userMail, assetRequest, row.getUnitDecimals(), row.getFileRow());
        try {
            tradeCollisionRetry.recordPendingTrade(userMail, row.getId(), assetRequest, request.resolution(),
                    request.note(), PendingTradeService.serializeCorrections(request));
        } catch (IllegalArgumentException refused) {
            throw new BadRequestException(capitalized(HeldTradeService.describe(row)) + " not recorded: " + refused.getMessage()
                    + "; it stays pending");
        }
    }

    private void recordUnchanged(UserMail userMail, PendingTradeEntity row) {
        AssetRequest assetRequest = HeldTradeService.asRequest(row);
        roundedUnitsSale.sellWhatIsHeldWhenRoundingExplainsTheExcess(userMail, assetRequest, row.getUnitDecimals(), row.getFileRow());
        tradeCollisionRetry.recordHeldTrade(userMail, row.getId(), assetRequest);
    }

    private ReleaseOutcome releaseWaiting(UserMail userMail, PendingTradeEntity anchor) {
        int recorded = 0;
        for (PendingTradeEntity waiting : heldTradeService.waitingBehind(anchor)) {
            Optional<TransactionEntity> resembled = heldTradeService.resembled(userMail, waiting);
            if (resembled.isPresent()) {
                return new ReleaseOutcome(recorded, "; " + recorded + " waiting rows recorded; "
                        + heldTradeService.holdOnRelease(waiting.getId(), resembled.get()));
            }
            try {
                recordUnchanged(userMail, waiting);
            } catch (IllegalArgumentException refused) {
                return new ReleaseOutcome(recorded, "; " + recorded + " waiting rows recorded; "
                        + heldTradeService.holdRefused(waiting.getId(), refused.getMessage()));
            }
            recorded++;
        }
        log.info("Pending trade resolved; {} waiting rows recorded", recorded);
        return new ReleaseOutcome(recorded, "; " + recorded + " waiting rows recorded");
    }

    private int releaseWaitingForDistinctKeys(UserMail userMail, List<PendingTradeEntity> rows) {
        Set<String> seenKeys = new LinkedHashSet<>();
        int totalReleased = 0;
        for (PendingTradeEntity row : rows) {
            String key = row.getStockCode() + "|" + row.getBrokerName() + "|" + row.getAccountHolderId();
            if (seenKeys.add(key)) {
                totalReleased += releaseWaiting(userMail, row).recorded();
            }
        }
        return totalReleased;
    }

    private static boolean isNonRecording(PendingTradeResolution resolution) {
        return resolution == PendingTradeResolution.NOT_A_TRADE || resolution == PendingTradeResolution.SAME_TRADE;
    }

    private static String capitalized(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private record ReleaseOutcome(int recorded, String summary) {
    }
}
