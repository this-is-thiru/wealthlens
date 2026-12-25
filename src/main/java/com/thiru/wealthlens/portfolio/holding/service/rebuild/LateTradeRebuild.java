package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.DeliveryTradeCorrection;
import com.thiru.wealthlens.portfolio.trade.service.TemporaryTransactionService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * A trade that lands before later entries of its key rebuilds the key (W-540d2c, W-540 C5): the stored lots and outcomes become
 * the date-ordered replay instead of FIFO over whatever was left. Called by {@code PortfolioService} after the trade is recorded,
 * inside the trade's own transaction, so a rolled-back trade leaves no rebuild. An in-order trade (the common case) is not late.
 *
 * <p>Late against a later <em>trade</em>: a key the replay cannot rebuild, or one holding a V1 or flowless trade, is refused by
 * the writer and the trade stands as recorded (d2a, Q-d2a a; Q-d2c1 a). A key refused because a gift debit or outward custody
 * transfer names lots the replay cannot move is refused, naming that gift or transfer (W-575, W-576); every other refusal lets
 * the trade stand. Late against a split, bonus or demerger already performed (W-540d3c, Q-d3c-2 a): the lot just recorded misses
 * it, so the key must be rebuilt to take it, and a key the rebuild refuses refuses the trade, naming the action — on every route,
 * where only the broker import refused it before.
 *
 * <p>A scheme's sales from the late trade's day on are priced again first (W-625, W-303b), since the rebuild reads the recorded charges.
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class LateTradeRebuild {

    private final TransactionRepository transactionRepository;
    private final HoldingRebuild holdingRebuild;
    private final TemporaryTransactionService temporaryTransactionService;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final Clock clock;
    private final ImportFileReads importFileReads;
    private final DeliveryTradeCorrection deliveryTradeCorrection;

    /** Rebuilds the trade's key when the trade comes before a later trade, or a performed action, of that key. */
    public void rebuildIfLate(UserMail userMail, AssetRequest assetRequest) {
        HoldingKey key = new HoldingKey(userMail.getEmail(), assetRequest.getStockCode(), assetRequest.getBrokerName(),
                assetRequest.getAccountHolderId());
        LocalDate tradeDate = assetRequest.getTransactionDate();
        if (isLate(userMail, key, tradeDate)) {
            rebuildLate(userMail, key, tradeDate);
        }
    }

    /**
     * Whether a trade of {@code key} dated {@code tradeDate} comes before a later trade, or a performed action, of that key, so
     * the key must be rebuilt to take it (W-540d2c, W-540d3c). A bulk route reads this per row and rebuilds each such key once
     * after all its rows instead of once per row (W-540p).
     */
    public boolean isLate(UserMail userMail, HoldingKey key, LocalDate tradeDate) {
        if (!performedActionsAfter(userMail, key, tradeDate).isEmpty()) {
            return true;
        }
        return lastTradeDate(key).filter(last -> tradeDate.isBefore(last)).isPresent();
    }

    /** Whether an action already performed on {@code key} falls after {@code tradeDate}, so a trade then must rebuild at once (W-540p). */
    public boolean hasPerformedActionAfter(UserMail userMail, HoldingKey key, LocalDate tradeDate) {
        return !performedActionsAfter(userMail, key, tradeDate).isEmpty();
    }

    /** Rebuilds {@code key} for a trade dated {@code tradeDate}, naming any performed action after it in the ledger first. */
    public void rebuildLate(UserMail userMail, HoldingKey key, LocalDate tradeDate) {
        rebuildLate(userMail, key, tradeDate, false);
    }

    /**
     * Rebuilds {@code key} for a trade dated {@code tradeDate}, naming any performed action after it in the ledger first. When
     * {@code holdOnRefusal} is true ({@code BROKER_IMPORT} route, W-586e e4 C2), a refused rebuild ({@code REFUSED_NOT_REPLAYED}
     * or {@code REFUSED_V1_FLOW}) throws {@link LateRebuildRefusedException} so the family rolls back and holds the earliest late
     * row; {@code REFUSED_MOVED_LOTS} still throws {@link IllegalArgumentException}.
     */
    public void rebuildLate(UserMail userMail, HoldingKey key, LocalDate tradeDate, boolean holdOnRefusal) {
        List<CorporateActionEntity> performedAfter = performedActionsAfter(userMail, key, tradeDate);
        if (!performedAfter.isEmpty()) {
            rebuildToTake(userMail, key, tradeDate, performedAfter);
            return;
        }
        log.info("Late trade of {} on {} dated {}: rebuilding its key", key.stockCode(), key.brokerName(), tradeDate);
        deliveryTradeCorrection.priceSchemeSalesFrom(userMail, key, tradeDate);
        HoldingRebuildResult rebuilt = holdingRebuild.rebuild(userMail, key);
        if (rebuilt.status() == HoldingRebuildStatus.REFUSED_MOVED_LOTS) {
            throw new IllegalArgumentException("This late entry at " + key.stockCode() + " cannot be replayed ("
                    + rebuilt.reason() + ")");
        }
        if (holdOnRefusal && (rebuilt.status() == HoldingRebuildStatus.REFUSED_NOT_REPLAYED
                || rebuilt.status() == HoldingRebuildStatus.REFUSED_V1_FLOW)) {
            throw new LateRebuildRefusedException(key, tradeDate, rebuilt.reason());
        }
    }

    private List<CorporateActionEntity> performedActionsAfter(UserMail userMail, HoldingKey key, LocalDate tradeDate) {
        return temporaryTransactionService.performedActionsAfter(userMail, key.stockCode(), tradeDate, key.brokerName());
    }

    private Optional<LocalDate> lastTradeDate(HoldingKey key) {
        return importFileReads.lastTradeDate(key,
                () -> transactionRepository.findLastTradeDates(key.email(), key.brokerName(), key.accountHolderId()));
    }

    /**
     * Names in the ledger every action already performed on {@code key} after {@code entryDate}, so an entry recorded late — a
     * trade (W-540d3c) or a security movement (W-574) — rebuilds taking the action.
     */
    public List<CorporateActionEntity> namePerformedActionsAfter(UserMail userMail, HoldingKey key, LocalDate entryDate) {
        List<CorporateActionEntity> actions = performedActionsAfter(userMail, key, entryDate);
        actions.forEach(action -> nameInLedger(key, action));
        return actions;
    }

    /**
     * The key takes each action through its replay: the ledger names the action for this holder first — the perform names only
     * the holders it reached, and this one may have held nothing then — and the key is rebuilt. A rebuild that refuses would leave
     * the lot missing the action, so the trade is refused instead.
     */
    private void rebuildToTake(UserMail userMail, HoldingKey key, LocalDate tradeDate, List<CorporateActionEntity> actions) {
        actions.forEach(action -> nameInLedger(key, action));
        log.info("Trade of {} on {} dated {} is before {} performed action(s): rebuilding its key", key.stockCode(),
                key.brokerName(), tradeDate, actions.size());
        deliveryTradeCorrection.priceSchemeSalesFrom(userMail, key, tradeDate);
        HoldingRebuildResult rebuilt = holdingRebuild.rebuild(userMail, key);
        if (rebuilt.status() != HoldingRebuildStatus.REBUILT && rebuilt.status() != HoldingRebuildStatus.UNCHANGED) {
            throw new IllegalArgumentException(key.stockCode() + "'s " + actions.stream()
                    .map(action -> action.getType() + " with record date " + action.getRecordDate())
                    .collect(Collectors.joining(", ")) + " is already applied, and this holding cannot be rebuilt to take it ("
                    + rebuilt.reason() + "), so a trade on " + tradeDate + " recorded now would miss it");
        }
    }

    /** A row naming no holder already covers every holder of the broker (W-546), so a second would apply the action twice. */
    private void nameInLedger(HoldingKey key, CorporateActionEntity action) {
        if (isInLedger(key, action, key.accountHolderId()) || isInLedger(key, action, null)) {
            return;
        }
        appliedCorporateActionRepository.save(AppliedCorporateActionEntity.builder()
                .corporateActionId(action.getId())
                .email(key.email())
                .stockCode(action.getStockCode())
                .brokerName(key.brokerName())
                .accountHolderId(key.accountHolderId())
                .appliedAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)))
                .build());
    }

    private boolean isInLedger(HoldingKey key, CorporateActionEntity action, String holderId) {
        return appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerNameAndAccountHolderId(action.getId(),
                key.email(), key.brokerName(), holderId);
    }
}
