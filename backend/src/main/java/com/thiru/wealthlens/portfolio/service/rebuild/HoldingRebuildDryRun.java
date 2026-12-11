package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.corporate.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.AppliedCorporateActionRepository;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replays every holding of one user from its trades and lists where the replay differs from what is stored — read-only, so the
 * replay is proven on real data before a rebuild writes with it (W-540d, W-540d1a). A property sale is its own entry, with no
 * trade behind it ({@code PropertySaleService}), so its rows are not compared. A holding a corporate action reached is listed as
 * not replayed until W-540d1b replays actions.
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HoldingRebuildDryRun {

    private final TransactionRepository transactionRepository;
    private final PortfolioRepository portfolioRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final UserChargeService userChargeService;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;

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
        Set<HoldingKey> applied = appliedCorporateActionRepository.findByEmail(email).stream()
                .map(HoldingRebuildDryRun::keyOf)
                .collect(Collectors.toSet());

        Set<HoldingKey> keys = new TreeSet<>(HoldingKey.READING_ORDER);
        keys.addAll(trades.keySet());
        keys.addAll(lots.keySet());
        keys.addAll(rows.keySet());
        List<HoldingDifference> differences = new ArrayList<>();
        for (HoldingKey key : keys) {
            Holding holding = new Holding(trades.getOrDefault(key, List.of()), lots.getOrDefault(key, List.of()),
                    rows.getOrDefault(key, List.of()));
            differences.addAll(applied.contains(key) || holding.isReachedByAction() ? List.of(notReplayed(key, holding))
                    : compare(email, key, holding));
        }
        log.info("Holding rebuild dry run: {} holdings, {} differences", keys.size(), differences.size());
        return differences;
    }

    private List<HoldingDifference> compare(String email, HoldingKey key, Holding holding) {
        List<String> tradeIds = holding.trades().stream().map(TransactionEntity::getId).toList();
        HoldingEntries entries = new HoldingEntries(holding.trades(), userChargeService.findForTransactions(email, tradeIds));
        return HoldingComparison.compare(key, HoldingReplay.replay(entries), holding.lots(), holding.rows(),
                holding.hasV1OrFlowlessTrade());
    }

    private static HoldingDifference notReplayed(HoldingKey key, Holding holding) {
        return new HoldingDifference(key.stockCode(), key.brokerName(), key.accountHolderId(), HoldingDifferenceKind.NOT_REPLAYED,
                key.stockCode(), "corporate action", "applied", "not replayed until W-540d1b", holding.hasV1OrFlowlessTrade());
    }

    private static HoldingKey keyOf(AppliedCorporateActionEntity applied) {
        return new HoldingKey(applied.getEmail(), applied.getStockCode(), applied.getBrokerName(), applied.getAccountHolderId());
    }

    /** One holding's stored rows: its trades in trade order, its lots and its sales' rows. */
    private record Holding(List<TransactionEntity> trades, List<AssetEntity> lots, List<TradeOutcomeEntity> rows) {

        /** A corporate action made or changed one of its trades, lots or rows; the ledger is checked beside it. */
        boolean isReachedByAction() {
            return trades.stream().anyMatch(trade -> trade.getCorporateActionType() != null || hasAny(trade.getCorporateActions()))
                    || lots.stream().anyMatch(lot -> lot.getCorporateActionType() != null || hasAny(lot.getCorporateActions()))
                    || rows.stream().anyMatch(row -> Boolean.TRUE.equals(row.getCorporateActionDerived())
                            || row.getAcquisitionCorporateAction() != null || hasAny(row.getAppliedCorporateActions()));
        }

        boolean hasV1OrFlowlessTrade() {
            return trades.stream().anyMatch(trade -> trade.getTradeFlow() != TradeFlow.V2);
        }

        private static boolean hasAny(List<?> actions) {
            return actions != null && !actions.isEmpty();
        }
    }
}
