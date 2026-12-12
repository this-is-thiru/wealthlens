package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.HoldingDifferenceKind;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.util.ArrayList;
import java.util.Collection;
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
 * Replays every holding of one user from its trades and the corporate actions performed on it, and lists where the replay differs
 * from what is stored — read-only, so the replay is proven on real data before a rebuild writes with it (W-540d, W-540d1a). A
 * property sale is its own entry, with no trade behind it ({@code PropertySaleService}), so its rows are not compared. Splits and
 * bonuses are replayed (W-540d1b1); a holding a demerger reached, or one an action marked without a ledger row behind it, is listed
 * as not replayed.
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HoldingRebuildDryRun {

    private static final Set<CorporateActionType> REPLAYED_ACTIONS = Set.of(CorporateActionType.STOCK_SPLIT, CorporateActionType.BONUS);

    private final TransactionRepository transactionRepository;
    private final PortfolioRepository portfolioRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final UserChargeService userChargeService;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final CorporateActionRepository corporateActionRepository;

    /** A page of the user's differences, holdings in reading order ({@link HoldingKey#READING_ORDER}). */
    public Page<HoldingDifference> differences(UserMail userMail, Pageable pageable) {
        List<HoldingDifference> all = differences(userMail.getEmail());
        int from = (int) Math.min(pageable.getOffset(), all.size());
        int to = Math.min(from + pageable.getPageSize(), all.size());
        return new PageImpl<>(all.subList(from, to), pageable, all.size());
    }

    private List<HoldingDifference> differences(String email) {
        Map<HoldingKey, List<TransactionEntity>> trades = transactionRepository.findRecordedInTradeOrder(email).stream()
                .collect(Collectors.groupingBy(HoldingKey::of, Collectors.toList()));
        Map<HoldingKey, List<AssetEntity>> lots = portfolioRepository.findByEmail(email).stream()
                .collect(Collectors.groupingBy(HoldingKey::of));
        Map<HoldingKey, List<TradeOutcomeEntity>> rows = tradeOutcomeRepository.findByEmail(email).stream()
                .filter(row -> row.getAssetType() != AssetType.LAND_OR_BUILDING)
                .collect(Collectors.groupingBy(HoldingKey::of));
        Map<HoldingKey, List<String>> appliedIds = appliedCorporateActionRepository.findByEmail(email).stream()
                .collect(Collectors.groupingBy(HoldingRebuildDryRun::keyOf,
                        Collectors.mapping(AppliedCorporateActionEntity::getCorporateActionId, Collectors.toList())));
        Map<String, CorporateActionEntity> actions = actionsById(appliedIds.values().stream().flatMap(List::stream).toList());

        Set<HoldingKey> keys = new TreeSet<>(HoldingKey.READING_ORDER);
        keys.addAll(trades.keySet());
        keys.addAll(lots.keySet());
        keys.addAll(rows.keySet());
        List<HoldingDifference> differences = new ArrayList<>();
        for (HoldingKey key : keys) {
            Holding holding = new Holding(trades.getOrDefault(key, List.of()), lots.getOrDefault(key, List.of()),
                    rows.getOrDefault(key, List.of()), appliedIds.getOrDefault(key, List.of()));
            differences.addAll(holding.notReplayedReason(actions)
                    .map(reason -> List.of(notReplayed(key, holding, reason)))
                    .orElseGet(() -> compare(email, key, holding, actions)));
        }
        log.info("Holding rebuild dry run: {} holdings, {} differences", keys.size(), differences.size());
        return differences;
    }

    private Map<String, CorporateActionEntity> actionsById(Collection<String> ids) {
        return corporateActionRepository.findAllById(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(CorporateActionEntity::getId, Function.identity()));
    }

    private List<HoldingDifference> compare(String email, HoldingKey key, Holding holding, Map<String, CorporateActionEntity> actions) {
        List<String> tradeIds = holding.trades().stream().map(TransactionEntity::getId).toList();
        HoldingEntries entries = new HoldingEntries(holding.trades(), userChargeService.findForTransactions(email, tradeIds),
                holding.performedActions(actions));
        return HoldingComparison.compare(key, HoldingReplay.replay(entries), holding.lots(), holding.rows(),
                holding.hasV1OrFlowlessTrade());
    }

    private static HoldingDifference notReplayed(HoldingKey key, Holding holding, String reason) {
        return new HoldingDifference(key.stockCode(), key.brokerName(), key.accountHolderId(), HoldingDifferenceKind.NOT_REPLAYED,
                key.stockCode(), "corporate action", "applied", reason, holding.hasV1OrFlowlessTrade());
    }

    private static HoldingKey keyOf(AppliedCorporateActionEntity applied) {
        return new HoldingKey(applied.getEmail(), applied.getStockCode(), applied.getBrokerName(), applied.getAccountHolderId());
    }

    /** One holding's stored rows: its trades in trade order, its lots, its sales' rows, and the actions its ledger rows name. */
    private record Holding(List<TransactionEntity> trades, List<AssetEntity> lots, List<TradeOutcomeEntity> rows,
                           List<String> appliedActionIds) {

        /** Why the replay cannot rebuild this holding yet, when it cannot. */
        Optional<String> notReplayedReason(Map<String, CorporateActionEntity> actions) {
            List<String> missing = appliedActionIds.stream().filter(id -> !actions.containsKey(id)).toList();
            if (!missing.isEmpty()) {
                return Optional.of("applied action no longer stored: " + missing);
            }
            Set<CorporateActionType> types = new TreeSet<>(markedTypes().toList());
            appliedActionIds.forEach(id -> types.add(actions.get(id).getType()));
            types.removeAll(REPLAYED_ACTIONS);
            if (!types.isEmpty()) {
                return Optional.of("not replayed: " + types);
            }
            if (appliedActionIds.isEmpty() && isReachedByAction()) {
                return Optional.of("reached by an action the applied-action ledger does not record");
            }
            return Optional.empty();
        }

        /** The ledger's actions, each with the allotments it wrote to this holding (a copy of the action on the transaction). */
        List<ReplayedAction> performedActions(Map<String, CorporateActionEntity> actions) {
            return appliedActionIds.stream().distinct().map(actions::get)
                    .map(action -> new ReplayedAction(action, trades.stream()
                            .filter(trade -> trade.getCorporateActionType() != null)
                            .filter(trade -> hasAny(trade.getCorporateActions()) && trade.getCorporateActions().stream()
                                    .anyMatch(copy -> Objects.equals(copy.getId(), action.getId())))
                            .toList()))
                    .toList();
        }

        /** A corporate action made or changed one of its trades, lots or rows; the ledger is checked beside it. */
        boolean isReachedByAction() {
            return trades.stream().anyMatch(trade -> trade.getCorporateActionType() != null || hasAny(trade.getCorporateActions()))
                    || lots.stream().anyMatch(lot -> lot.getCorporateActionType() != null || hasAny(lot.getCorporateActions()))
                    || rows.stream().anyMatch(row -> Boolean.TRUE.equals(row.getCorporateActionDerived())
                            || row.getAcquisitionCorporateAction() != null || hasAny(row.getAppliedCorporateActions()));
        }

        /** An allotment carries no flow by design (W-283a1 C1a), so only a trade received as one counts. */
        boolean hasV1OrFlowlessTrade() {
            return trades.stream().anyMatch(trade -> trade.getCorporateActionType() == null && trade.getTradeFlow() != TradeFlow.V2);
        }

        /** Every action type its trades, lots and rows were marked with. */
        private Stream<CorporateActionType> markedTypes() {
            Stream<CorporateActionType> tradeMarks = trades.stream().flatMap(trade -> marks(trade.getCorporateActionType(),
                    trade.getCorporateActions()));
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
