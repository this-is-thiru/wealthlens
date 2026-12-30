package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningSuggestion;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningSuggestion.EventBetween;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningSuggestion.NoQuantityReason;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods.BrokerHolder;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes read-only opening suggestions for each holding key that has pending {@code EXCEEDS_HOLDING} sales not behind
 * a blocking gap (W-586g g2, D-1471). Nothing is stored; the caller confirms by posting an opening through
 * {@code POST /api/v1/me/portfolio/movements}.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class OpeningSuggestions {

    static final String CORPORATE_ACTION_REASON = "a corporate action falls between; enter the opening yourself";

    private static final Comparator<BalanceChange> WALK_ORDER = Comparator.comparing(BalanceChange::date)
            .thenComparingInt(change -> change.delta() > 0 ? 0 : 1);

    private final PendingTradeRepository pendingTradeRepository;
    private final HoldingLedger holdingLedger;
    private final CorporateActionRepository corporateActionRepository;
    private final CoveredPeriods coveredPeriods;
    private final SecurityMovementService securityMovementService;
    private final InstrumentService instrumentService;

    public List<OpeningSuggestion> suggest(String email) {
        Map<HoldingKey, List<PendingTradeEntity>> heldByKey = unblockedHeldByKey(email);
        if (heldByKey.isEmpty()) {
            return List.of();
        }
        List<HoldingEntry> entries = holdingLedger.entriesOf(email);
        Map<String, String> names = instrumentService.namesOf(heldByKey.keySet().stream().map(HoldingKey::stockCode).collect(Collectors.toSet()));
        List<OpeningSuggestion> suggestions = new ArrayList<>();
        for (Map.Entry<HoldingKey, List<PendingTradeEntity>> entry : heldByKey.entrySet()) {
            suggestForKey(entry.getKey(), entry.getValue(), entries, Optional.ofNullable(names.get(entry.getKey().stockCode()))).ifPresent(suggestions::add);
        }
        return suggestions;
    }

    /** Counts unblocked held sales from one import on keys with an {@code EXCEEDS_HOLDING} row (C5). */
    public int countSuggestibleHeldSales(String email, BrokerName broker, String holderId, Set<String> idempotencyKeys) {
        if (idempotencyKeys.isEmpty()) {
            return 0;
        }
        return (int) unblockedHeldByKey(email).entrySet().stream()
                .filter(entry -> entry.getKey().brokerName() == broker && holderId.equals(entry.getKey().accountHolderId()))
                .flatMap(entry -> entry.getValue().stream())
                .filter(row -> row.getTransactionType() == TransactionType.SELL)
                .filter(row -> row.getIdempotencyKey() != null && idempotencyKeys.contains(row.getIdempotencyKey()))
                .count();
    }

    private Map<HoldingKey, List<PendingTradeEntity>> unblockedHeldByKey(String email) {
        List<PendingTradeEntity> pending = pendingTradeRepository.findByEmailAndStatusInOrder(
                email, PendingTradeStatus.PENDING);
        if (pending.isEmpty()) {
            return Map.of();
        }
        Map<BrokerHolder, List<Range>> gapsByPair = new HashMap<>();
        Map<HoldingKey, List<PendingTradeEntity>> grouped = new TreeMap<>(HoldingKey.READING_ORDER);
        for (PendingTradeEntity row : pending) {
            if (!isHeldForOpening(row)) {
                continue;
            }
            List<Range> blocking = gapsByPair.computeIfAbsent(
                    new BrokerHolder(row.getBrokerName(), row.getAccountHolderId()),
                    pair -> coveredPeriods.blockingGaps(email, pair.broker(), pair.holderId()));
            if (CoverageTimeline.blockingGapBefore(blocking, row.getTransactionDate()).isEmpty()) {
                grouped.computeIfAbsent(HoldingKey.of(row), ignored -> new ArrayList<>()).add(row);
            }
        }
        grouped.values().removeIf(rows -> rows.stream().noneMatch(row -> row.getReasonCode() == PendingReasonCode.EXCEEDS_HOLDING));
        return grouped;
    }

    private static boolean isHeldForOpening(PendingTradeEntity row) {
        return row.getTransactionDate() != null
                && row.getTradeNature() != TradeNature.INTRADAY
                && (row.getReasonCode() == PendingReasonCode.EXCEEDS_HOLDING
                        || row.getReasonCode() == PendingReasonCode.WAITING_BEHIND);
    }

    private Optional<OpeningSuggestion> suggestForKey(HoldingKey key, List<PendingTradeEntity> heldRows,
                                                      List<HoldingEntry> entries, Optional<String> stockName) {
        List<PendingTradeEntity> heldSales = heldRows.stream()
                .filter(row -> row.getTransactionType() == TransactionType.SELL).toList();
        LocalDate earliestHeld = heldRows.stream().map(PendingTradeEntity::getTransactionDate)
                .min(LocalDate::compareTo).orElseThrow();
        LocalDate firstFact = securityMovementService.earliestRecordedEntryDate(key)
                .filter(date -> date.isBefore(earliestHeld))
                .orElse(earliestHeld);
        LocalDate openOn = firstFact.minusDays(1);
        LocalDate lastHeld = heldSales.stream().map(PendingTradeEntity::getTransactionDate)
                .max(LocalDate::compareTo).orElseThrow();
        List<String> pendingIds = heldSales.stream().map(PendingTradeEntity::getId).toList();
        List<EventBetween> eventsBetween = eventsBetween(key.stockCode(), openOn, lastHeld);
        if (!eventsBetween.isEmpty()) {
            return Optional.of(new OpeningSuggestion(key.stockCode(), key.brokerName(), key.accountHolderId(),
                    openOn, Optional.empty(), Optional.of(CORPORATE_ACTION_REASON), pendingIds, stockName,
                    Optional.of(NoQuantityReason.CORPORATE_ACTION_BETWEEN), eventsBetween));
        }
        double deepestShortfall = deepestShortfall(key, heldRows, entries, lastHeld);
        if (deepestShortfall <= 0 || DoubleUtil.equal(deepestShortfall, 0.0)) {
            return Optional.empty();
        }
        return Optional.of(new OpeningSuggestion(key.stockCode(), key.brokerName(), key.accountHolderId(),
                openOn, Optional.of(deepestShortfall), Optional.empty(), pendingIds, stockName, Optional.empty(), List.of()));
    }

    private List<EventBetween> eventsBetween(String stockCode, LocalDate openOn, LocalDate lastHeld) {
        return corporateActionRepository.findByStockCodeAndTypeIn(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS)
                .stream()
                .map(action -> new EventBetween(action.getId(), action.getType(), actionDate(action)))
                .filter(event -> event.date() != null && event.date().isAfter(openOn) && !event.date().isAfter(lastHeld))
                .sorted(Comparator.comparing(EventBetween::date)).toList();
    }

    private static LocalDate actionDate(CorporateActionEntity action) {
        return action.getExDate() != null ? action.getExDate() : action.getRecordDate();
    }

    private static double deepestShortfall(HoldingKey key, List<PendingTradeEntity> heldRows, List<HoldingEntry> entries,
                                           LocalDate through) {
        List<BalanceChange> changes = new ArrayList<>();
        entries.stream().filter(entry -> !entry.date().isAfter(through))
                .map(entry -> new BalanceChange(entry.date(), entry.quantityChange(key)))
                .filter(change -> change.delta() != 0)
                .forEach(changes::add);
        for (PendingTradeEntity row : heldRows) {
            if (!row.getTransactionDate().isAfter(through)) {
                double delta = row.getTransactionType() == TransactionType.BUY ? row.getQuantity() : -row.getQuantity();
                changes.add(new BalanceChange(row.getTransactionDate(), delta));
            }
        }
        changes.sort(WALK_ORDER);
        double balance = 0.0;
        double minBalance = 0.0;
        for (BalanceChange change : changes) {
            balance += change.delta();
            if (balance < minBalance) {
                minBalance = balance;
            }
        }
        return -minBalance;
    }

    private record BalanceChange(LocalDate date, double delta) {
    }
}
