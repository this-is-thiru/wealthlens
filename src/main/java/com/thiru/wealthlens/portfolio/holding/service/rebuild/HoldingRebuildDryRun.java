package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingDifferenceKind;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods.BrokerHolder;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replays every holding of one user from its trades, its security movements and the corporate actions performed on it, and lists
 * where the replay differs from what is stored — read-only, so the replay is proven on real data before a rebuild writes with it
 * (W-540d, W-540d1a, W-540h1). A
 * property sale is its own entry, with no trade behind it ({@code PropertySaleService}), so its rows are not compared. Splits and
 * bonuses are replayed (W-540d1b1), and demergers across the family of holdings they join (W-540d1b2). A holding an action marked
 * without a ledger row behind it, or whose ledger names an action no longer stored, is listed as not replayed.
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HoldingRebuildDryRun {

    private static final Set<CorporateActionType> REPLAYED_ACTIONS = Set.of(CorporateActionType.STOCK_SPLIT, CorporateActionType.BONUS,
            CorporateActionType.DEMERGER, CorporateActionType.MERGER, CorporateActionType.CONSOLIDATION_WITH_CASH,
            CorporateActionType.SCHEME_MERGER, CorporateActionType.SEGREGATED_PORTFOLIO,
            CorporateActionType.RIGHTS_ENTITLEMENT, CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE,
            CorporateActionType.PARTLY_PAID_CALL, CorporateActionType.BOND_FACE_VALUE_REDUCTION);
    private static final Set<CorporateActionType> IDENTITY_ONLY_ACTIONS = Set.of(CorporateActionType.NAME_OR_SYMBOL_CHANGE,
            CorporateActionType.ISIN_CHANGE);

    private final TransactionRepository transactionRepository;
    private final PortfolioRepository portfolioRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final SecurityMovementRepository securityMovementRepository;
    private final CustodyTransferRepository custodyTransferRepository;
    private final CustodyTransferLotRepository custodyTransferLotRepository;
    private final UserChargeService userChargeService;
    private final CoveredPeriods coveredPeriods;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final CorporateActionRepository corporateActionRepository;
    private final CorporateActionLegRepository corporateActionLegRepository;

    /** A page of the user's differences, holdings in reading order ({@link HoldingKey#READING_ORDER}). */
    public Page<HoldingDifference> differences(UserMail userMail, Pageable pageable) {
        List<HoldingDifference> all = differences(userMail.getEmail());
        int from = (int) Math.min(pageable.getOffset(), all.size());
        int to = Math.min(from + pageable.getPageSize(), all.size());
        return new PageImpl<>(all.subList(from, to), pageable, all.size());
    }

    private List<HoldingDifference> differences(String email) {
        Snapshot snapshot = snapshot(new SnapshotScope.WholeUser(email));
        PricedSnapshot priced = priced(email, snapshot, snapshot.families());
        List<HoldingDifference> differences = new ArrayList<>();
        for (Set<HoldingKey> family : snapshot.families()) {
            differences.addAll(replayOf(family, priced).differences());
        }
        log.info("Holding rebuild dry run: {} holdings, {} differences", snapshot.keys().size(), differences.size());
        return differences;
    }

    /**
     * The family a holding belongs to, replayed once and compared with what is stored: what a rebuild of it would write
     * (W-540d2a). Empty when the user has no entry, lot or row under the key.
     */
    public Optional<FamilyReplay> familyOf(String email, HoldingKey key) {
        Snapshot snapshot = snapshot(SnapshotScope.ofKeys(email, List.of(key)));
        return snapshot.families().stream().filter(family -> family.contains(key)).findFirst()
                .map(family -> replayOf(family, priced(email, snapshot, List.of(family))));
    }

    public List<HoldingKey> familyKeys(String email, List<HoldingKey> candidates) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        return snapshot(SnapshotScope.ofKeys(email, candidates)).families().stream()
                .filter(family -> candidates.stream().anyMatch(family::contains))
                .flatMap(Set::stream).sorted(HoldingKey.READING_ORDER).toList();
    }

    /** Groups the file's keys with existing relatives and demerger targets that its trades can bring into existence. */
    public Map<HoldingKey, List<HoldingKey>> importFamilies(String email, Map<HoldingKey, LocalDate> lastDates) {
        if (lastDates.isEmpty()) {
            return Map.of();
        }
        Snapshot snapshot = snapshot(new SnapshotScope.WholeUser(email));
        Set<HoldingKey> keys = new TreeSet<>(HoldingKey.READING_ORDER);
        keys.addAll(snapshot.keys());
        keys.addAll(lastDates.keySet());
        Map<HoldingKey, List<String>> actionIds = new HashMap<>(snapshot.stored().appliedIds());
        Map<String, CorporateActionEntity> actions = new HashMap<>(snapshot.actions());
        lastDates.forEach((key, lastDate) -> {
            List<String> ids = new ArrayList<>(actionIds.getOrDefault(key, List.of()));
            corporateActionRepository.findByStockCodeAndTypeIn(key.stockCode(), List.of(CorporateActionType.DEMERGER)).stream()
                    .filter(action -> !Optional.ofNullable(action.getExDate()).orElse(action.getRecordDate()).isAfter(lastDate))
                    .forEach(action -> {
                        actions.put(action.getId(), action);
                        ids.add(action.getId());
                    });
            actionIds.put(key, ids);
        });
        Map<HoldingKey, List<HoldingKey>> byKey = new HashMap<>();
        for (Set<HoldingKey> family : families(keys, actionIds, actions, snapshot.legs())) {
            List<HoldingKey> ordered = List.copyOf(family);
            family.stream().filter(lastDates::containsKey).forEach(key -> byKey.put(key, ordered));
        }
        return byKey;
    }

    /** Includes the action's target holdings before a credit is created, so they are locked and compared together. */
    public List<HoldingKey> actionFamilyKeys(String email, List<HoldingKey> candidates, CorporateActionEntity action,
                                             List<CorporateActionLegEntity> legs) {
        return actionFamilies(snapshot(new SnapshotScope.WholeUser(email)), candidates, action, legs).stream().flatMap(Set::stream)
                .distinct().sorted(HoldingKey.READING_ORDER).toList();
    }

    public List<ActionHistory> actionHistories(String email, List<HoldingKey> candidates, CorporateActionEntity action,
                                               List<CorporateActionLegEntity> legs) {
        Snapshot snapshot = snapshot(new SnapshotScope.WholeUser(email));
        List<Set<HoldingKey>> families = actionFamilies(snapshot, candidates, action, legs);
        PricedSnapshot priced = priced(email, snapshot, families);
        return families.stream()
                .map(family -> historyOf(candidates.stream().filter(family::contains).findFirst().orElseThrow(), family, priced))
                .toList();
    }

    private static List<Set<HoldingKey>> actionFamilies(Snapshot snapshot, List<HoldingKey> candidates,
                                                        CorporateActionEntity action, List<CorporateActionLegEntity> legs) {
        List<Set<HoldingKey>> result = new ArrayList<>();
        for (Set<HoldingKey> source : snapshot.families()) {
            Optional<HoldingKey> candidate = candidates.stream().filter(source::contains).findFirst();
            if (candidate.isEmpty()) {
                continue;
            }
            HoldingKey key = candidate.get();
            Set<HoldingKey> expanded = new TreeSet<>(HoldingKey.READING_ORDER);
            expanded.addAll(source);
            convertedCodes(action, legs).map(code -> new HoldingKey(key.email(), code, key.brokerName(), key.accountHolderId()))
                    .forEach(expanded::add);
            snapshot.families().stream().filter(family -> family.stream().anyMatch(expanded::contains)).forEach(expanded::addAll);
            result.add(expanded);
        }
        return result;
    }

    /** Reads each affected family once, after the caller has acquired the holding locks. */
    public List<ActionHistory> actionHistories(String email, List<HoldingKey> candidates) {
        Snapshot snapshot = snapshot(new SnapshotScope.WholeUser(email));
        List<Set<HoldingKey>> families = snapshot.families().stream()
                .filter(family -> candidates.stream().anyMatch(family::contains)).toList();
        PricedSnapshot priced = priced(email, snapshot, families);
        return families.stream()
                .map(family -> historyOf(candidates.stream().filter(family::contains).findFirst().orElseThrow(), family, priced))
                .toList();
    }

    public record ActionHistory(HoldingKey key, FamilyReplay current, HoldingEntries entries) {

        public List<TransactionEntity> bonusTransactions(CorporateActionEntity action) {
            HoldingKey creditKey = new HoldingKey(key.email(), action.getStockCode(), key.brokerName(), key.accountHolderId());
            return entries.trades().stream().filter(trade -> creditKey.equals(HoldingKey.of(trade)))
                    .filter(trade -> trade.getTransactionType() == TransactionType.BUY && belongsToAction(trade, action))
                    .toList();
        }

        /**
         * The family's recorded conversion credits of one action: its allotment BUYs, whatever their stock code, for this key's
         * holder and broker (W-540e2b2, W-540i1). A conversion's target is a different stock from the action's source.
         */
        public List<TransactionEntity> conversionTransactions(CorporateActionEntity action) {
            return entries.trades().stream()
                    .filter(trade -> trade.getTransactionType() == TransactionType.BUY && belongsToAction(trade, action))
                    .filter(trade -> Objects.equals(key.brokerName(), trade.getBrokerName())
                            && Objects.equals(key.accountHolderId(), trade.getAccountHolderId()))
                    .toList();
        }

        public boolean hasInterveningTrades(LocalDate exDate) {
            return entries.trades().stream().filter(trade -> trade.getCorporateActionType() == null
                    || trade.getTransactionType() == TransactionType.SELL)
                    .anyMatch(trade -> trade.getTransactionDate() == null || !trade.getTransactionDate().isBefore(exDate))
                    || current.storedRows().stream().anyMatch(row -> row.getSellDate() == null || !row.getSellDate().isBefore(exDate));
        }

        public List<ReplayedAction> actionsAfter(CorporateActionEntity action) {
            return withAction(action, List.of(), List.of()).actions().stream()
                    .dropWhile(performed -> !action.getId().equals(performed.action().getId())).skip(1).toList();
        }

        public FamilyReplay preview(CorporateActionEntity action, List<TransactionEntity> credits,
                                    List<CorporateActionLegEntity> legs) {
            return compare(current.family(), current.storedLots(), current.storedRows(), current.hasV1OrFlowlessTrade(),
                    withAction(action, credits, legs));
        }

        private HoldingEntries withAction(CorporateActionEntity action, List<TransactionEntity> credits,
                                          List<CorporateActionLegEntity> legs) {
            List<ReplayedAction> actions = new ArrayList<>(entries.actions());
            actions.removeIf(performed -> action.getId().equals(performed.action().getId()));
            actions.add(new ReplayedAction(action, credits, legs));
            return new HoldingEntries(entries.trades(), entries.chargesByTransactionId(), actions, entries.movements(),
                    entries.custodyTransfers(), entries.blockingGaps());
        }
    }

    private static boolean belongsToAction(TransactionEntity trade, CorporateActionEntity action) {
        if (trade.getCorporateActionType() != action.getType() || !Holding.hasAny(trade.getCorporateActions())) {
            return false;
        }
        boolean named = trade.getCorporateActions().stream().anyMatch(copy -> Objects.equals(action.getId(), copy.getId()));
        if (!named || action.getType() != CorporateActionType.BONUS || Objects.equals(trade.getTransactionDate(), action.getAllotmentDate())) {
            return named;
        }
        // The legacy writer also stamped older transactions with later actions. The credit day identifies its owning bonus.
        return trade.getCorporateActions().stream().noneMatch(copy -> copy.getType() == CorporateActionType.BONUS
                && Objects.equals(trade.getTransactionDate(), copy.getAllotmentDate()));
    }

    private Snapshot snapshot(SnapshotScope scope) {
        String email = scope.email();
        List<AppliedCorporateActionEntity> applied = appliedCorporateActionRepository.findByEmail(email);
        Map<String, CorporateActionEntity> preloadedActions = null;
        Map<String, List<CorporateActionLegEntity>> preloadedLegs = null;
        RawRows raw;
        if (scope instanceof SnapshotScope.WholeUser) {
            raw = readWholeUser(email);
        } else {
            SnapshotScope.StockCodes scoped = (SnapshotScope.StockCodes) scope;
            List<String> appliedActionIds = applied.stream().map(AppliedCorporateActionEntity::getCorporateActionId)
                    .filter(Objects::nonNull).toList();
            preloadedActions = appliedActionIds.isEmpty() ? Map.of() : actionsById(appliedActionIds);
            preloadedLegs = legsById(preloadedActions.keySet());
            Set<String> closure = linkedCodes(scoped.codes(), applied, preloadedActions, preloadedLegs);
            raw = readScoped(email, closure);
        }
        Map<HoldingKey, List<AssetEntity>> lots = raw.lots().stream().collect(Collectors.groupingBy(HoldingKey::of));
        Map<HoldingKey, List<TradeOutcomeEntity>> rows = raw.rows().stream()
                .filter(row -> row.getAssetType() != AssetType.LAND_OR_BUILDING)
                .collect(Collectors.groupingBy(HoldingKey::of));
        Map<HoldingKey, List<SecurityMovementEntity>> movements = raw.movements().stream()
                .collect(Collectors.groupingBy(HoldingKey::of));
        Map<String, List<CustodyTransferLotEntity>> custodyLots = raw.custodyTransfers().isEmpty() ? Map.of()
                : custodyTransferLotRepository.findByTransferIdIn(
                        raw.custodyTransfers().stream().map(CustodyTransferEntity::getId).toList()).stream()
                        .collect(Collectors.groupingBy(CustodyTransferLotEntity::getTransferId));
        Set<HoldingKey> keys = keysOf(email, raw.recorded(), lots.keySet(), rows.keySet(), movements.keySet(), raw.custodyTransfers());
        Map<HoldingKey, List<String>> appliedIds = appliedIdsByKey(applied, keys);
        Map<String, CorporateActionEntity> actions = preloadedActions != null ? preloadedActions
                : actionsById(appliedIds.values().stream().flatMap(List::stream).toList());
        Map<String, List<CorporateActionLegEntity>> legs = preloadedLegs != null ? preloadedLegs : legsById(actions.keySet());
        return new Snapshot(keys, new Stored(raw.recorded(), lots, rows, movements, raw.custodyTransfers(), custodyLots, appliedIds),
                actions, legs, families(keys, appliedIds, actions, legs), coveredPeriods.blockingGaps(email));
    }

    private RawRows readWholeUser(String email) {
        return new RawRows(
                transactionRepository.findRecordedInTradeOrder(email),
                portfolioRepository.findByEmail(email),
                tradeOutcomeRepository.findByEmail(email),
                securityMovementRepository.findByEmail(email),
                custodyTransferRepository.findByEmailAndVoidedFalse(email));
    }

    private RawRows readScoped(String email, Set<String> stockCodes) {
        if (stockCodes.isEmpty()) {
            return new RawRows(List.of(), List.of(), List.of(), List.of(), List.of());
        }
        return new RawRows(
                transactionRepository.findRecordedInTradeOrder(email, stockCodes),
                portfolioRepository.findByEmailAndStockCodeIn(email, stockCodes),
                tradeOutcomeRepository.findByEmailAndStockCodeIn(email, stockCodes),
                securityMovementRepository.findByEmailAndStockCodeIn(email, stockCodes),
                custodyTransferRepository.findByEmailAndStockCodeInAndVoidedFalse(email, stockCodes));
    }

    private static Set<HoldingKey> keysOf(String email, List<TransactionEntity> recorded, Set<HoldingKey> lotKeys,
                                          Set<HoldingKey> rowKeys, Set<HoldingKey> movementKeys,
                                          List<CustodyTransferEntity> custodyTransfers) {
        Set<HoldingKey> keys = new TreeSet<>(HoldingKey.READING_ORDER);
        recorded.forEach(trade -> keys.add(HoldingKey.of(trade)));
        keys.addAll(lotKeys);
        keys.addAll(rowKeys);
        keys.addAll(movementKeys);
        custodyTransfers.forEach(transfer -> {
            keys.add(new HoldingKey(email, transfer.getStockCode(), transfer.getFromBroker(), transfer.getAccountHolderId()));
            keys.add(new HoldingKey(email, transfer.getStockCode(), transfer.getToBroker(), transfer.getAccountHolderId()));
        });
        return keys;
    }

    /**
     * Closure of {@code seedCodes} under the user's applied corporate actions: an applied row on code X whose action's
     * {@link #convertedCodes} include Y links X and Y both ways (W-604 p3, D-1480).
     */
    private static Set<String> linkedCodes(Set<String> seedCodes, List<AppliedCorporateActionEntity> applied,
                                           Map<String, CorporateActionEntity> actions,
                                           Map<String, List<CorporateActionLegEntity>> legs) {
        Set<String> closure = new HashSet<>(seedCodes);
        boolean added = true;
        while (added) {
            added = false;
            for (AppliedCorporateActionEntity row : applied) {
                String source = row.getStockCode();
                CorporateActionEntity action = actions.get(row.getCorporateActionId());
                if (source == null || action == null) {
                    continue;
                }
                List<String> targets = convertedCodes(action, legs.getOrDefault(action.getId(), List.of()))
                        .filter(Objects::nonNull).toList();
                if (closure.contains(source) || targets.stream().anyMatch(closure::contains)) {
                    added |= closure.add(source);
                    for (String target : targets) {
                        added |= closure.add(target);
                    }
                }
            }
        }
        return closure;
    }

    /** Which stock codes a snapshot reads for one user: every holding, or the closure of specific stock codes (W-604 p3). */
    private sealed interface SnapshotScope {

        String email();

        static SnapshotScope ofKeys(String email, Collection<HoldingKey> keys) {
            Set<String> codes = keys.stream().map(HoldingKey::stockCode).filter(Objects::nonNull).collect(Collectors.toSet());
            return new StockCodes(email, codes);
        }

        record WholeUser(String email) implements SnapshotScope {
        }

        record StockCodes(String email, Set<String> codes) implements SnapshotScope {
        }
    }

    private record RawRows(List<TransactionEntity> recorded, List<AssetEntity> lots, List<TradeOutcomeEntity> rows,
                           List<SecurityMovementEntity> movements, List<CustodyTransferEntity> custodyTransfers) {
    }

    /** The typed legs of the actions named, by action id: a conversion reads its target instrument and ratio from them (W-540i1). */
    private Map<String, List<CorporateActionLegEntity>> legsById(Collection<String> actionIds) {
        if (actionIds.isEmpty()) {
            return Map.of();
        }
        return corporateActionLegRepository.findByCorporateActionIdInOrderByCorporateActionIdAscLegIndexAsc(actionIds).stream()
                .collect(Collectors.groupingBy(CorporateActionLegEntity::getCorporateActionId));
    }

    /** A snapshot with its trades' charges, a type of its own so that no family is replayed without them. */
    private record PricedSnapshot(Snapshot snapshot, Map<String, UserChargeEntity> chargesByTransactionId) {
    }

    /** What the user's stored rows, actions, legs and families were when read. */
    private record Snapshot(Set<HoldingKey> keys, Stored stored, Map<String, CorporateActionEntity> actions,
                            Map<String, List<CorporateActionLegEntity>> legs, List<Set<HoldingKey>> families,
                            Map<BrokerHolder, List<Range>> accountGaps) {

        /** The gaps of each member's own account. */
        private Map<HoldingKey, List<Range>> blockingGaps(Set<HoldingKey> family) {
            Map<HoldingKey, List<Range>> gaps = new HashMap<>();
            for (HoldingKey key : family) {
                gaps.put(key, accountGaps.getOrDefault(new BrokerHolder(key.brokerName(), key.accountHolderId()), List.of()));
            }
            return gaps;
        }
    }

    /**
     * One family's replay beside its stored rows (W-540d2a).
     *
     * @param notReplayed why the replay cannot rebuild the family, when it cannot; then {@code replayed} is null
     * @param replayed the whole family's replay
     * @param storedLots the family's stored lots, sold out or not
     * @param storedRows the family's stored outcome rows, property sales left out
     * @param differences where the replay differs from the stored rows, as the dry run lists them
     * @param hasV1OrFlowlessTrade the family holds a trade of the removed V1 flow, or one recorded before trades named their flow
     */
    public record FamilyReplay(Set<HoldingKey> family, Optional<String> notReplayed, ReplayedHolding replayed,
                               List<AssetEntity> storedLots, List<TradeOutcomeEntity> storedRows,
                               List<HoldingDifference> differences, boolean hasV1OrFlowlessTrade, boolean hasTrades) {
    }

    /**
     * The ledger's action ids by holding. A row with no account holder is one V49 backfilled from the date watermark, which named
     * none: it stands for every holder the user has at that broker (W-546). The replay works out entitlement from the open
     * holding immediately before the ex-date (W-540e1).
     */
    private static Map<HoldingKey, List<String>> appliedIdsByKey(List<AppliedCorporateActionEntity> applied, Set<HoldingKey> keys) {
        Map<HoldingKey, List<String>> byKey = new HashMap<>();
        for (AppliedCorporateActionEntity row : applied) {
            List<String> holderIds = row.getAccountHolderId() != null ? List.of(row.getAccountHolderId())
                    : keys.stream().filter(key -> Objects.equals(key.brokerName(), row.getBrokerName()))
                            .map(HoldingKey::accountHolderId).distinct().toList();
            for (String holderId : holderIds) {
                byKey.computeIfAbsent(new HoldingKey(row.getEmail(), row.getStockCode(), row.getBrokerName(), holderId),
                        ignored -> new ArrayList<>()).add(row.getCorporateActionId());
            }
        }
        return byKey;
    }

    private Map<String, CorporateActionEntity> actionsById(Collection<String> ids) {
        return corporateActionRepository.findAllById(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(CorporateActionEntity::getId, Function.identity()));
    }

    /**
     * One family replayed once and compared key by key. A family that cannot be replayed lists each of its stored holdings once, as
     * not replayed.
     */
    private static FamilyReplay replayOf(Set<HoldingKey> family, PricedSnapshot priced) {
        return historyOf(family.iterator().next(), family, priced).current();
    }

    private static ActionHistory historyOf(HoldingKey key, Set<HoldingKey> family, PricedSnapshot priced) {
        Snapshot snapshot = priced.snapshot();
        Holding holding = snapshot.stored().holdingOf(family);
        Optional<String> reason = holding.notReplayedReason(snapshot.actions());
        if (reason.isPresent()) {
            List<HoldingDifference> notReplayed = family.stream().filter(snapshot.keys()::contains)
                    .map(memberKey -> notReplayed(memberKey, holding, reason.get())).toList();
            FamilyReplay refused = new FamilyReplay(family, reason, null, holding.lots(), holding.rows(), notReplayed,
                    holding.hasV1OrFlowlessTrade(), !holding.trades().isEmpty());
            return new ActionHistory(key, refused, new HoldingEntries(holding.trades(), Map.of(), List.of(),
                    holding.movements(), holding.custodyTransfers()));
        }
        HoldingEntries entries = entriesOf(family, priced, holding);
        FamilyReplay current = compare(family, holding.lots(), holding.rows(), holding.hasV1OrFlowlessTrade(), entries);
        if (!current.replayed().refusedActions().isEmpty()) {
            String refusalReason = String.join("; ", current.replayed().refusedActions().values());
            List<HoldingDifference> notReplayed = family.stream().filter(snapshot.keys()::contains)
                    .map(memberKey -> notReplayed(memberKey, holding, refusalReason)).toList();
            return new ActionHistory(key, new FamilyReplay(family, Optional.of(refusalReason), current.replayed(), holding.lots(),
                    holding.rows(), notReplayed, holding.hasV1OrFlowlessTrade(), !holding.trades().isEmpty()), entries);
        }
        return new ActionHistory(key, current, entries);
    }

    /** Reads the same stored family as the rebuild, projecting the checkpoint's openings as void. */
    public ReplayedHolding beforeOpening(HoldingKey key, LocalDate date, Set<String> openingIds, boolean includeDay) {
        String email = key.email();
        Snapshot snapshot = snapshot(SnapshotScope.ofKeys(email, List.of(key)));
        Set<HoldingKey> family = snapshot.families().stream().filter(keys -> keys.contains(key)).findFirst().orElseThrow();
        Holding holding = snapshot.stored().holdingOf(family);
        holding.notReplayedReason(snapshot.actions()).ifPresent(reason -> {
            throw new IllegalArgumentException(reason);
        });
        HoldingEntries entries = entriesOf(family, priced(email, snapshot, List.of(family)), holding);
        HoldingEntries projected = new HoldingEntries(entries.trades(), entries.chargesByTransactionId(), entries.actions(),
                entries.movements().stream().filter(row -> !openingIds.contains(row.getId())).toList(),
                entries.custodyTransfers(), entries.blockingGaps());
        return HoldingReplay.beforeOpening(projected, holding.lots(), date, includeDay);
    }

    /** Reads the charges of every family's trades at once: read family by family they were most of the check's queries (W-687). */
    private PricedSnapshot priced(String email, Snapshot snapshot, Collection<Set<HoldingKey>> families) {
        List<String> tradeIds = families.stream().flatMap(family -> snapshot.stored().holdingOf(family).trades().stream())
                .map(TransactionEntity::getId).distinct().toList();
        return new PricedSnapshot(snapshot, userChargeService.findForTransactions(email, tradeIds));
    }

    private static HoldingEntries entriesOf(Set<HoldingKey> family, PricedSnapshot priced, Holding holding) {
        Snapshot snapshot = priced.snapshot();
        Map<String, UserChargeEntity> charges = holding.trades().stream().map(TransactionEntity::getId)
                .filter(priced.chargesByTransactionId()::containsKey).distinct()
                .collect(Collectors.toMap(Function.identity(), priced.chargesByTransactionId()::get));
        return new HoldingEntries(holding.trades(), charges,
                holding.performedActions(snapshot.actions(), snapshot.legs()), holding.movements(),
                holding.custodyTransfers(), snapshot.blockingGaps(family));
    }

    private static FamilyReplay compare(Set<HoldingKey> family, List<AssetEntity> storedLots, List<TradeOutcomeEntity> storedRows,
                                        boolean legacy, HoldingEntries entries) {
        ReplayedHolding replayed = HoldingReplay.replay(entries, storedLots);
        Map<String, HoldingKey> saleKeys = entries.trades().stream()
                .collect(Collectors.toMap(TransactionEntity::getId, HoldingKey::of, (first, second) -> first));
        List<HoldingDifference> differences = new ArrayList<>();
        for (HoldingKey key : family) {
            differences.addAll(HoldingComparison.compare(key, replayedFor(key, replayed, saleKeys),
                    storedLots.stream().filter(lot -> key.equals(HoldingKey.of(lot))).toList(),
                    storedRows.stream().filter(row -> key.equals(HoldingKey.of(row))).toList(), legacy));
        }
        return new FamilyReplay(family, Optional.empty(), replayed, storedLots, storedRows, differences, legacy,
                !entries.trades().isEmpty() || !entries.movements().isEmpty());
    }

    /** The part of a family's replay that belongs to one key: its lots, and the sales made under it. */
    private static ReplayedHolding replayedFor(HoldingKey key, ReplayedHolding replayed, Map<String, HoldingKey> saleKeys) {
        return new ReplayedHolding(
                replayed.lots().stream().filter(lot -> key.equals(HoldingKey.of(lot))).toList(),
                replayed.rowsBySale().entrySet().stream().filter(sale -> key.equals(saleKeys.get(sale.getKey())))
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)),
                replayed.refusedSales().entrySet().stream().filter(sale -> key.equals(saleKeys.get(sale.getKey())))
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)),
                List.of(), List.of(), replayed.refusedActions(), replayed.refusedMovedLots(),
                replayed.shortSales().stream().filter(sale -> key.equals(saleKeys.get(sale.transactionId()))).toList());
    }

    /**
     * The user's holdings grouped into families, in reading order: a demerger or a conversion joins the holding it was applied to
     * with the holdings of the stocks it moves lots to for the same broker and holder (W-540d1b2, W-540i1). Every other holding is
     * a family of its own.
     */
    private static List<Set<HoldingKey>> families(Set<HoldingKey> keys, Map<HoldingKey, List<String>> appliedIds,
                                                  Map<String, CorporateActionEntity> actions,
                                                  Map<String, List<CorporateActionLegEntity>> legsByActionId) {
        Map<HoldingKey, HoldingKey> leader = new HashMap<>();
        keys.forEach(key -> leader.put(key, key));
        appliedIds.forEach((key, ids) -> ids.stream().map(actions::get).filter(Objects::nonNull)
                .flatMap(action -> convertedCodes(action, legsByActionId.getOrDefault(action.getId(), List.of())))
                .forEach(code -> join(leader, key, new HoldingKey(key.email(), code, key.brokerName(), key.accountHolderId()))));
        Map<HoldingKey, Set<HoldingKey>> byLeader = new HashMap<>();
        leader.keySet().forEach(key -> byLeader.computeIfAbsent(leaderOf(leader, key), ignored -> new TreeSet<>(HoldingKey.READING_ORDER))
                .add(key));
        return byLeader.values().stream()
                .sorted(Comparator.comparing((Set<HoldingKey> family) -> family.iterator().next(), HoldingKey.READING_ORDER))
                .toList();
    }

    /**
     * The stock codes one action moves lots to: a demerger's main and demerged stocks, or a conversion's target instruments
     * (W-540i1). Empty for an action that leaves lots under their own code.
     */
    private static Stream<String> convertedCodes(CorporateActionEntity action, List<CorporateActionLegEntity> legs) {
        if (action.getType() == CorporateActionType.DEMERGER) {
            return demergerCodes(action);
        }
        if (!CorporateActionType.CONVERSION_ACTIONS.contains(action.getType())) {
            return Stream.empty();
        }
        return legs.stream().filter(leg -> leg.getKind() == CorporateActionLegKind.TO_INSTRUMENT)
                .map(CorporateActionLegEntity::getTargetStockCode);
    }

    private static Stream<String> demergerCodes(CorporateActionEntity demerger) {
        var detail = demerger.getDemergerDetail();
        if (detail == null) {
            return Stream.empty();
        }
        Stream<String> demerged = detail.getDemergerStocks() == null ? Stream.empty()
                : detail.getDemergerStocks().stream().map(DemergerDetail.DemergerStock::getStockCode);
        return Stream.concat(Stream.ofNullable(detail.getMainStockCode()), demerged);
    }

    private static void join(Map<HoldingKey, HoldingKey> leader, HoldingKey first, HoldingKey second) {
        leader.putIfAbsent(first, first);
        leader.putIfAbsent(second, second);
        leader.put(leaderOf(leader, first), leaderOf(leader, second));
    }

    private static HoldingKey leaderOf(Map<HoldingKey, HoldingKey> leader, HoldingKey key) {
        HoldingKey current = key;
        while (!leader.get(current).equals(current)) {
            current = leader.get(current);
        }
        return current;
    }

    private static HoldingDifference notReplayed(HoldingKey key, Holding holding, String reason) {
        return new HoldingDifference(key.stockCode(), key.brokerName(), key.accountHolderId(), HoldingDifferenceKind.NOT_REPLAYED,
                key.stockCode(), "corporate action", "applied", reason, holding.hasV1OrFlowlessTrade());
    }

    /** The user's stored rows, read once, by holding. */
    private record Stored(List<TransactionEntity> recorded, Map<HoldingKey, List<AssetEntity>> lots,
                          Map<HoldingKey, List<TradeOutcomeEntity>> rows,
                          Map<HoldingKey, List<SecurityMovementEntity>> movements,
                          List<CustodyTransferEntity> custodyTransfers,
                          Map<String, List<CustodyTransferLotEntity>> custodyLots,
                          Map<HoldingKey, List<String>> appliedIds) {

        /** A family's rows: its trades in trade order, its lots, its sales' rows, its movements and the actions its ledger rows name. */
        Holding holdingOf(Set<HoldingKey> family) {
            List<SecurityMovementEntity> familyMovements = family.stream()
                    .flatMap(key -> movements.getOrDefault(key, List.of()).stream()).toList();
            return new Holding(recorded.stream().filter(trade -> family.contains(HoldingKey.of(trade))).toList(),
                    family.stream().flatMap(key -> lots.getOrDefault(key, List.of()).stream()).toList(),
                    family.stream().flatMap(key -> rows.getOrDefault(key, List.of()).stream()).toList(),
                    withPairedCredits(familyMovements),
                    custodyEntriesOf(family),
                    family.stream().flatMap(key -> appliedIds.getOrDefault(key, List.of()).stream()).toList());
        }

        /** A giver's debit movements need the credits they pair with, which name the giver lots they debited (W-576). */
        private List<SecurityMovementEntity> withPairedCredits(List<SecurityMovementEntity> direct) {
            Set<String> debitIds = direct.stream()
                    .filter(movement -> movement.getDirection() == MovementDirection.DEBIT && !movement.isVoided())
                    .map(SecurityMovementEntity::getId).collect(Collectors.toSet());
            if (debitIds.isEmpty()) {
                return direct;
            }
            List<SecurityMovementEntity> all = new ArrayList<>(direct);
            Set<String> seen = direct.stream().map(SecurityMovementEntity::getId).collect(Collectors.toSet());
            movements.values().stream().flatMap(List::stream)
                    .filter(movement -> movement.getDirection() == MovementDirection.CREDIT && !movement.isVoided())
                    .filter(movement -> movement.getCounterpartyMovementId() != null
                            && debitIds.contains(movement.getCounterpartyMovementId()))
                    .filter(movement -> seen.add(movement.getId()))
                    .forEach(all::add);
            return all;
        }

        private List<HoldingEntries.CustodyTransferEntry> custodyEntriesOf(Set<HoldingKey> family) {
            List<HoldingEntries.CustodyTransferEntry> entries = new ArrayList<>();
            for (CustodyTransferEntity transfer : custodyTransfers) {
                List<CustodyTransferLotEntity> moved = custodyLots.getOrDefault(transfer.getId(), List.of());
                boolean fromHere = family.stream().anyMatch(key -> touches(key, transfer, transfer.getFromBroker()));
                boolean toHere = family.stream().anyMatch(key -> touches(key, transfer, transfer.getToBroker()));
                if (fromHere) {
                    entries.add(new HoldingEntries.CustodyTransferEntry(transfer, moved, true));
                }
                if (toHere) {
                    entries.add(new HoldingEntries.CustodyTransferEntry(transfer, moved, false));
                }
            }
            return entries;
        }

        private static boolean touches(HoldingKey key, CustodyTransferEntity transfer, BrokerName brokerName) {
            return Objects.equals(key.stockCode(), transfer.getStockCode())
                    && Objects.equals(key.accountHolderId(), transfer.getAccountHolderId())
                    && key.brokerName() == brokerName;
        }
    }

    /** One holding's, or one family's, stored rows: its trades in trade order, its lots, its sales' rows, its movements, custody entries, and its ledger's actions. */
    private record Holding(List<TransactionEntity> trades, List<AssetEntity> lots, List<TradeOutcomeEntity> rows,
                           List<SecurityMovementEntity> movements,
                           List<HoldingEntries.CustodyTransferEntry> custodyTransfers,
                           List<String> appliedActionIds) {

        /** Why the replay cannot rebuild this holding yet, when it cannot. */
        Optional<String> notReplayedReason(Map<String, CorporateActionEntity> actions) {
            List<String> missing = appliedActionIds.stream().filter(id -> !actions.containsKey(id)).toList();
            if (!missing.isEmpty()) {
                return Optional.of("applied action no longer stored: " + missing);
            }
            List<String> actionsWithoutExDate = appliedActionIds.stream().distinct()
                    .filter(id -> REPLAYED_ACTIONS.contains(actions.get(id).getType()) && actions.get(id).getExDate() == null)
                    .sorted().toList();
            if (!actionsWithoutExDate.isEmpty()) {
                return Optional.of("applied action has no ex-date: " + actionsWithoutExDate);
            }
            Set<CorporateActionType> types = new TreeSet<>(markedTypes().toList());
            appliedActionIds.forEach(id -> types.add(actions.get(id).getType()));
            types.removeAll(REPLAYED_ACTIONS);
            types.removeAll(IDENTITY_ONLY_ACTIONS);
            if (!types.isEmpty()) {
                return Optional.of("not replayed: " + types);
            }
            boolean hasReplayedLedgerRow = appliedActionIds.stream()
                    .map(actions::get)
                    .anyMatch(action -> !IDENTITY_ONLY_ACTIONS.contains(action.getType()));
            if (!hasReplayedLedgerRow && isReachedByAction()) {
                return Optional.of("reached by an action the applied-action ledger does not record");
            }
            return Optional.empty();
        }

        /** The ledger's lot-changing actions, each with the allotments it wrote to this holding (a copy of the action on the transaction). */
        List<ReplayedAction> performedActions(Map<String, CorporateActionEntity> actions,
                                              Map<String, List<CorporateActionLegEntity>> legsByActionId) {
            return appliedActionIds.stream().distinct().map(actions::get)
                    .filter(action -> !IDENTITY_ONLY_ACTIONS.contains(action.getType()))
                    .map(action -> new ReplayedAction(action, trades.stream().filter(trade -> belongsToAction(trade, action)).toList(),
                            legsByActionId.getOrDefault(action.getId(), List.of())))
                    .toList();
        }

        /** A lot-changing corporate action made or changed one of its trades, lots or rows; the ledger is checked beside it. */
        boolean isReachedByAction() {
            return markedTypes().anyMatch(type -> !IDENTITY_ONLY_ACTIONS.contains(type))
                    || rows.stream().anyMatch(row -> Boolean.TRUE.equals(row.getCorporateActionDerived()));
        }

        /** An allotment carries no flow by design (W-283a1 C1a), so only a trade received as one counts. */
        boolean hasV1OrFlowlessTrade() {
            return trades.stream().anyMatch(trade -> (trade.getCorporateActionType() == null || trade.getTransactionType() == TransactionType.SELL)
                    && trade.getTradeFlow() != TradeFlow.V2);
        }

        /** Every action type its trades, lots and rows were marked with. */
        private Stream<CorporateActionType> markedTypes() {
            Stream<CorporateActionType> tradeMarks = trades.stream().flatMap(trade -> marks(trade.getCorporateActionType(),
                    trade.getCorporateActions()).filter(type -> trade.getTransactionType() != TransactionType.SELL
                            || trade.getCorporateActionType() != CorporateActionType.BUYBACK || type != CorporateActionType.BUYBACK));
            Stream<CorporateActionType> lotMarks = lots.stream().flatMap(lot -> marks(lot.getCorporateActionType(),
                    lot.getCorporateActions()));
            Stream<CorporateActionType> rowMarks = rows.stream().flatMap(row -> marks(row.getAcquisitionCorporateAction(),
                    row.getAppliedCorporateActions()));
            return Stream.of(tradeMarks, lotMarks, rowMarks).flatMap(Function.identity());
        }

        private static Stream<CorporateActionType> marks(CorporateActionType type, List<CorporateActionEntity> copies) {
            Stream<CorporateActionType> copied = copies == null ? Stream.empty() : copies.stream().map(CorporateActionEntity::getType);
            return Stream.concat(Stream.ofNullable(type), copied).filter(Objects::nonNull);
        }

        private static boolean hasAny(List<?> actions) {
            return actions != null && !actions.isEmpty();
        }
    }
}
