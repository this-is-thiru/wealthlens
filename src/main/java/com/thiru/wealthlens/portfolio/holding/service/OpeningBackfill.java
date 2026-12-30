package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.OpeningRestRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningRestRefusal.Reason;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.OpeningPositions.Checkpoint;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.ReplayedHolding;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.ReplayedSaleLots;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.service.DeliveryTradeCorrection;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PendingTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.portfolio.trade.service.SaleShortfall;
import com.thiru.wealthlens.portfolio.trade.service.TradeCollisionRetry;
import com.thiru.wealthlens.portfolio.trade.service.TradeCorporateActions;
import com.thiru.wealthlens.portfolio.trade.service.TransactionService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Retires an opening only when committed broker coverage and replayed facts account for it. */
@Service
@RequiredArgsConstructor
public class OpeningBackfill {

    private final PlatformTransactionManager transactionManager;
    private final TradeCollisionRetry tradeCollisionRetry;
    private final HoldingKeyLock holdingKeyLock;
    private final OpeningPositions openings;
    private final CoveredPeriods coveredPeriods;
    private final PendingTradeService pendingTradeService;
    private final HeldTradeService heldTradeService;
    private final TradeCorporateActions tradeCorporateActions;
    private final TransactionService transactions;
    private final PortfolioService portfolioService;
    private final LateTradeRebuild lateTradeRebuild;
    private final HoldingRebuildDryRun dryRun;
    private final HoldingRebuild holdingRebuild;
    private final DeliveryTradeCorrection deliveryTradeCorrection;

    public List<String> check(UserMail user, List<PendingTradeEntity> rows) {
        return rows.stream().filter(OpeningBackfill::isCheckpointRow).map(HoldingKey::of).distinct()
                .sorted(HoldingKey.READING_ORDER).flatMap(key -> checkKey(user, key).stream()).toList();
    }

    public static boolean isCheckpointRow(PendingTradeEntity row) {
        return row.getReasonCode() == PendingReasonCode.BEFORE_OPENING;
    }

    public boolean stillBeforeOpening(PendingTradeEntity row) {
        return openings.first(HoldingKey.of(row)).filter(opening -> opening.holdsTradeOn(row.getTransactionDate())).isPresent();
    }

    private List<String> checkKey(UserMail user, HoldingKey key) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return tradeCollisionRetry.attempt(() -> Objects.requireNonNull(
                    transaction.execute(status -> retire(user, key, false, null))));
        } catch (CheckpointRefusal refusal) {
            transaction.executeWithoutResult(status -> restate(key, refusal));
            return List.of();
        }
    }

    /**
     * Retires {@code row}'s key by keeping the unexplained difference as a smaller residual opening in the same transaction
     * (W-602, D-1462). Refusals roll back and throw an {@link ExplainedRefusalException}.
     */
    public List<String> keepResidual(UserMail user, PendingTradeEntity row, String note) {
        HoldingKey key = HoldingKey.of(row);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return tradeCollisionRetry.attempt(() -> Objects.requireNonNull(
                    transaction.execute(status -> retire(user, key, true, note))));
        } catch (CheckpointRefusal refusal) {
            throw new ExplainedRefusalException(refusal.getMessage(), refusal.facts);
        }
    }

    private void restate(HoldingKey key, CheckpointRefusal refusal) {
        holdingKeyLock.holdFor(key);
        pendingTradeService.openRows(key).stream().filter(row -> refusal.ids.contains(row.getId()))
                .filter(OpeningBackfill::isCheckpointRow).forEach(row -> row.setReason(refusal.getMessage()));
    }

    private List<String> retire(UserMail user, HoldingKey key, boolean allowResidual, String note) {
        holdingKeyLock.holdFor(key);
        var opening = openings.first(key);
        if (opening.isEmpty()) {
            if (allowResidual) {
                throw new CheckpointRefusal(List.of(), OpeningRestRefusal.of(Reason.NO_OPENING), "No active opening exists for " + key.stockCode());
            }
            return List.of();
        }
        Checkpoint checkpoint = opening.get();
        List<PendingTradeEntity> held = pendingTradeService.openRows(key).stream().filter(OpeningBackfill::isCheckpointRow)
                .filter(row -> checkpoint.holdsTradeOn(row.getTransactionDate()))
                .sorted(Comparator.comparing(PendingTradeEntity::getTransactionDate)
                        .thenComparing(PendingTradeEntity::getFileRow, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        if (held.isEmpty()) {
            if (allowResidual) {
                throw new CheckpointRefusal(List.of(), OpeningRestRefusal.of(Reason.NO_TRADE_WAITS),
                        "No BEFORE_OPENING rows wait before " + checkpoint.description());
            }
            return List.of();
        }
        List<String> ids = held.stream().map(PendingTradeEntity::getId).toList();
        if (allowResidual && checkpoint.movements().size() > 1) {
            String listed = checkpoint.movements().stream()
                    .map(m -> m.getId() + " (" + SaleShortfall.wholeOrDecimal(m.getQuantity()) + ")")
                    .collect(Collectors.joining(", "));
            throw new CheckpointRefusal(ids, OpeningRestRefusal.of(Reason.SEVERAL_OPENINGS),
                    checkpoint.movements().size() + " openings sit on " + checkpoint.date()
                    + " (" + listed + "); keeping a residual opening is only allowed for a single opening"
                    + " — void and restate them");
        }
        LocalDate earliest = held.getFirst().getTransactionDate();
        if (!coveredThrough(key, earliest, checkpoint.coverageThrough())) {
            throw new CheckpointRefusal(ids, OpeningRestRefusal.of(Reason.DATES_NOT_COVERED),
                    checkpoint.description() + "; " + checkpoint.coverageNeeded());
        }
        tradeCorporateActions.dueActions(user, key.stockCode(), checkpoint.date(), key.brokerName()).stream()
                .findFirst().ifPresent(action -> {
                    throw new CheckpointRefusal(ids, OpeningRestRefusal.of(Reason.CORPORATE_ACTION_DUE),
                            "A corporate action of " + key.stockCode() + " ("
                            + action.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ", ex-date "
                            + Objects.requireNonNullElse(action.getExDate(), action.getRecordDate())
                            + ") is due; once it is performed, ask for a release");
                });
        try {
            complete(user, key, checkpoint, held, earliest, allowResidual, note);
        } catch (IllegalArgumentException | IllegalStateException | DataIntegrityViolationException refused) {
            if (TradeCollisionRetry.isCollision(refused)) {
                throw refused;
            }
            String reason = refused instanceof DataIntegrityViolationException integrity
                    ? Objects.toString(integrity.getMostSpecificCause().getMessage(), "").lines().findFirst()
                            .orElse("could not save the rebuild")
                    : refused.getMessage();
            throw new CheckpointRefusal(ids, factsOf(refused), allowResidual ? reason : "Opening differs: " + reason);
        }
        return ids;
    }

    private static RefusalFacts factsOf(RuntimeException refused) {
        return refused instanceof ExplainedRefusalException explained ? explained.getFacts() : OpeningRestRefusal.of(Reason.HISTORY_NOT_WORKED_OUT);
    }

    private boolean coveredThrough(HoldingKey key, LocalDate first, LocalDate last) {
        return coveredPeriods.timelineForHolder(key.email(), key.brokerName(), key.accountHolderId()).islands().stream()
                .anyMatch(island -> !first.isBefore(island.coversFrom()) && !last.isAfter(island.coversTo()));
    }

    private static boolean soldBy(ReplayedHolding replay, String saleId, LocalDate date) {
        return replay.rowsBySale().get(saleId).stream().noneMatch(row -> row.getSellDate().isAfter(date));
    }

    private void complete(UserMail user, HoldingKey key, Checkpoint checkpoint, List<PendingTradeEntity> held,
                          LocalDate earliest, boolean allowResidual, String note) {
        lateTradeRebuild.namePerformedActionsAfter(user, key, earliest);
        dryRun.familyKeys(key.email(), List.of(key)).forEach(holdingKeyLock::holdFor);
        Set<String> openingIds = checkpoint.movements().stream().map(SecurityMovementEntity::getId).collect(Collectors.toSet());
        for (PendingTradeEntity row : held) {
            if (heldTradeService.resembled(user, row).isPresent()) {
                throw new ExplainedRefusalException(HeldTradeService.describe(row) + " resembles a trade entered by hand",
                        OpeningRestRefusal.of(Reason.RESEMBLES_ENTERED_BY_HAND));
            }
            var request = HeldTradeService.asRequest(row);
            String id = transactions.recordNewImportTrade(user, request).getId();
            portfolioService.priceOpeningBackfill(user, request, id, () -> {
                ReplayedHolding replay = dryRun.beforeOpening(key, checkpoint.date(), openingIds, checkpoint.endsDay());
                if (replay.refusedSales().containsKey(id)) {
                    throw new IllegalArgumentException(replay.refusedSales().get(id));
                }
                return ReplayedSaleLots.of(replay, id, other -> soldBy(replay, other, request.getTransactionDate()));
            });
        }
        ReplayedHolding replay = dryRun.beforeOpening(key, checkpoint.date(), openingIds, checkpoint.endsDay());
        requireComparable(replay);
        double derived = replay.lots().stream().filter(lot -> key.equals(HoldingKey.of(lot)))
                .filter(lot -> lot.getAvailableFrom() == null || !lot.getAvailableFrom().isAfter(checkpoint.date()))
                .mapToDouble(lot -> lot.getQuantity()).sum();
        if (allowResidual) {
            requireResidualEligible(derived, checkpoint);
        } else if (!DoubleUtil.equal(derived, checkpoint.quantity())) {
            throw new IllegalArgumentException("derived " + SaleShortfall.wholeOrDecimal(derived) + " on " + checkpoint.date()
                    + ", opening states " + SaleShortfall.wholeOrDecimal(checkpoint.quantity())
                    + "; upload the missing trade or transfer, or void the opening");
        }
        openings.voidAtCheckpoint(checkpoint);
        if (allowResidual) {
            SecurityMovementEntity original = checkpoint.movements().getFirst();
            openings.saveResidual(original, checkpoint.quantity() - derived, derived);
        }
        deliveryTradeCorrection.priceSchemeSalesFrom(user, key, earliest);
        var rebuilt = holdingRebuild.rebuild(user, key);
        if (rebuilt.reason() != null) {
            throw new IllegalArgumentException(rebuilt.reason());
        }
        PendingTradeResolution resolution = allowResidual
                ? PendingTradeResolution.KEEP_RESIDUAL_OPENING : PendingTradeResolution.RECORD;
        for (PendingTradeEntity row : held) {
            if (!heldTradeService.markRecordedIfPending(row, resolution, note, null)) {
                throw new IllegalStateException("A trade was already resolved");
            }
        }
    }

    private static void requireResidualEligible(double derived, Checkpoint checkpoint) {
        double stated = checkpoint.quantity();
        if (DoubleUtil.equal(derived, 0.0) || derived < 0.0) {
            throw OpeningRestRefusal.ofShares(Reason.NO_SHARES_FOUND, derived, stated, "derived 0 on " + checkpoint.date()
                    + "; keeping a residual opening requires a positive derived quantity");
        }
        if (DoubleUtil.equal(derived, stated)) {
            throw OpeningRestRefusal.ofShares(Reason.NOTHING_LEFT, derived, stated,
                    "derived " + SaleShortfall.wholeOrDecimal(derived) + " equals the opening on "
                    + checkpoint.date() + "; ask for a release to retire it");
        }
        if (derived > stated) {
            throw OpeningRestRefusal.ofShares(Reason.MORE_FOUND_THAN_STATED, derived, stated,
                    "derived " + SaleShortfall.wholeOrDecimal(derived) + " on " + checkpoint.date()
                    + " exceeds the opening of " + SaleShortfall.wholeOrDecimal(stated)
                    + "; a sale or transfer is missing — upload it or void the opening");
        }
    }

    private static void requireComparable(ReplayedHolding replay) {
        if (!replay.refusedSales().isEmpty() || !replay.refusedActions().isEmpty() || !replay.refusedMovedLots().isEmpty()) {
            throw new IllegalArgumentException("History could not be replayed: " + replay.refusedSales().values()
                    + replay.refusedActions().values() + replay.refusedMovedLots().values());
        }
    }

    private static final class CheckpointRefusal extends IllegalArgumentException {

        private final List<String> ids;
        private final transient RefusalFacts facts;

        private CheckpointRefusal(List<String> ids, RefusalFacts facts, String reason) {
            super(reason);
            this.ids = ids;
            this.facts = facts;
        }
    }
}
