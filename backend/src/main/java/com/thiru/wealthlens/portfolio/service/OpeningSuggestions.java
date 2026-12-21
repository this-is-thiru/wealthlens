package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.dto.CoverageTimeline;
import com.thiru.wealthlens.portfolio.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.dto.OpeningSuggestion;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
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
    private final TransactionRepository transactionRepository;
    private final SecurityMovementRepository securityMovementRepository;
    private final CustodyTransferRepository custodyTransferRepository;
    private final CorporateActionRepository corporateActionRepository;
    private final CoveredPeriods coveredPeriods;
    private final SecurityMovementService securityMovementService;

    public List<OpeningSuggestion> suggest(String email) {
        Map<HoldingKey, List<PendingTradeEntity>> heldByKey = unblockedHeldByKey(email);
        if (heldByKey.isEmpty()) {
            return List.of();
        }
        UserFacts facts = new UserFacts(
                transactionRepository.findRecordedInTradeOrder(email),
                securityMovementRepository.findByEmailAndVoidedFalse(email),
                custodyTransferRepository.findByEmailAndVoidedFalse(email));
        List<OpeningSuggestion> suggestions = new ArrayList<>();
        for (Map.Entry<HoldingKey, List<PendingTradeEntity>> entry : heldByKey.entrySet()) {
            suggestForKey(entry.getKey(), entry.getValue(), facts).ifPresent(suggestions::add);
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

    private Optional<OpeningSuggestion> suggestForKey(HoldingKey key, List<PendingTradeEntity> heldRows, UserFacts facts) {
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
        if (hasCorporateActionBetween(key.stockCode(), openOn, lastHeld)) {
            return Optional.of(new OpeningSuggestion(key.stockCode(), key.brokerName(), key.accountHolderId(),
                    openOn, Optional.empty(), Optional.of(CORPORATE_ACTION_REASON), pendingIds));
        }
        double deepestShortfall = deepestShortfall(key, heldRows, facts, lastHeld);
        if (deepestShortfall <= 0 || DoubleUtil.equal(deepestShortfall, 0.0)) {
            return Optional.empty();
        }
        return Optional.of(new OpeningSuggestion(key.stockCode(), key.brokerName(), key.accountHolderId(),
                openOn, Optional.of(deepestShortfall), Optional.empty(), pendingIds));
    }

    private boolean hasCorporateActionBetween(String stockCode, LocalDate openOn, LocalDate lastHeld) {
        return corporateActionRepository.findByStockCodeAndTypeIn(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS)
                .stream()
                .map(OpeningSuggestions::actionDate)
                .anyMatch(date -> date != null && date.isAfter(openOn) && !date.isAfter(lastHeld));
    }

    private static LocalDate actionDate(CorporateActionEntity action) {
        return action.getExDate() != null ? action.getExDate() : action.getRecordDate();
    }

    private static double deepestShortfall(HoldingKey key, List<PendingTradeEntity> heldRows, UserFacts facts,
                                           LocalDate through) {
        List<BalanceChange> changes = new ArrayList<>();
        addTradeChanges(changes, key, facts.trades(), through);
        addMovementChanges(changes, key, facts.movements(), through);
        addTransferChanges(changes, key, facts.transfers(), through);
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

    private static void addTradeChanges(List<BalanceChange> changes, HoldingKey key, List<TransactionEntity> trades,
                                        LocalDate through) {
        for (TransactionEntity trade : trades) {
            if (isWalkableTrade(trade, key, through)) {
                double delta = trade.getTransactionType() == TransactionType.BUY ? trade.getQuantity() : -trade.getQuantity();
                changes.add(new BalanceChange(trade.getTransactionDate(), delta));
            }
        }
    }

    private static boolean isWalkableTrade(TransactionEntity trade, HoldingKey key, LocalDate through) {
        return trade.getVoidedAt() == null
                && trade.getTradeNature() != TradeNature.INTRADAY
                && trade.getQuantity() != null
                && HoldingKey.of(trade).equals(key)
                && !trade.getTransactionDate().isAfter(through);
    }

    private static void addMovementChanges(List<BalanceChange> changes, HoldingKey key,
                                           List<SecurityMovementEntity> movements, LocalDate through) {
        for (SecurityMovementEntity movement : movements) {
            if (HoldingKey.of(movement).equals(key) && !movement.getMovementDate().isAfter(through)) {
                double delta = movement.getDirection() == MovementDirection.CREDIT
                        ? movement.getQuantity() : -movement.getQuantity();
                changes.add(new BalanceChange(movement.getMovementDate(), delta));
            }
        }
    }

    private static void addTransferChanges(List<BalanceChange> changes, HoldingKey key,
                                           List<CustodyTransferEntity> transfers, LocalDate through) {
        for (CustodyTransferEntity transfer : transfers) {
            if (!key.stockCode().equals(transfer.getStockCode())
                    || !key.accountHolderId().equals(transfer.getAccountHolderId())
                    || transfer.getTransferDate().isAfter(through)) {
                continue;
            }
            if (key.brokerName() == transfer.getToBroker()) {
                changes.add(new BalanceChange(transfer.getTransferDate(), transfer.getQuantity()));
            } else if (key.brokerName() == transfer.getFromBroker()) {
                changes.add(new BalanceChange(transfer.getTransferDate(), -transfer.getQuantity()));
            }
        }
    }

    private record BrokerHolder(BrokerName broker, String holderId) {
    }

    private record UserFacts(List<TransactionEntity> trades, List<SecurityMovementEntity> movements,
                             List<CustodyTransferEntity> transfers) {
    }

    private record BalanceChange(LocalDate date, double delta) {
    }
}
