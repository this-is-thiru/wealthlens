package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.portfolio.trade.dto.RecordedShareEvidence.SaleNotTraced;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Names the purchase or credit behind a sale stored before V86, which no row recorded then, so a cost choice made on that purchase
 * reaches the sale (W-752). The holding is replayed and only the missing link is written: no amount, lot or sale changes. A sale
 * whose replay does not point to one purchase alone is left as it is and named to the caller, never guessed.
 */
@Service
@RequiredArgsConstructor
public class SaleSourceLinks {

    private final TradeOutcomeRepository outcomes;
    private final HoldingRebuildDryRun dryRun;

    /** What a trace wrote, and the sales it could not follow. */
    public record Trace(boolean linked, List<SaleNotTraced> notTraced) {
        public Trace {
            notTraced = List.copyOf(notTraced);
        }
    }

    /** This holding and the holder's others in the share with a sale to trace, in the order their locks are taken. */
    public List<HoldingKey> holdingsToTrace(HoldingKey key) {
        return Stream.concat(Stream.of(key), outcomes.brokersOfSalesWithoutSource(key.email(), key.accountHolderId(), key.stockCode()).stream()
                        .map(broker -> new HoldingKey(key.email(), key.stockCode(), broker, key.accountHolderId())))
                .distinct().sorted(HoldingKey.READING_ORDER).toList();
    }

    /** Traces every sale without a source in these holdings, whose locks the caller holds. */
    public Trace trace(List<HoldingKey> holdings) {
        boolean linked = false;
        List<SaleNotTraced> notTraced = new ArrayList<>();
        for (HoldingKey key : holdings) {
            Optional<FamilyReplay> family = dryRun.familyOf(key.email(), key);
            if (family.isEmpty()) {
                continue;
            }
            Map<String, List<TradeOutcomeEntity>> sales = family.get().storedRows().stream()
                    .filter(row -> key.equals(HoldingKey.of(row)) && row.getSourceSellTransactionId() != null)
                    .collect(Collectors.groupingBy(TradeOutcomeEntity::getSourceSellTransactionId));
            for (Map.Entry<String, List<TradeOutcomeEntity>> sale : sales.entrySet()) {
                List<TradeOutcomeContext> replayed = family.get().notReplayed().isPresent() ? List.of()
                        : family.get().replayed().rowsBySale().getOrDefault(sale.getKey(), List.of());
                for (TradeOutcomeEntity row : sale.getValue()) {
                    if (row.getSourceBuyEntryId() != null) {
                        continue;
                    }
                    Optional<String> source = sourceOf(row, replayed);
                    if (source.isPresent()) {
                        row.setSourceBuyEntryId(source.get());
                        outcomes.save(row);
                        linked = true;
                    } else {
                        notTraced.add(new SaleNotTraced(sale.getKey(), row.getSellDate()));
                    }
                }
            }
        }
        return new Trace(linked, notTraced.stream().distinct().toList());
    }

    /** The one purchase every matching replayed row names; two lots alike in day, quantity and price cannot be told apart. */
    private static Optional<String> sourceOf(TradeOutcomeEntity row, List<TradeOutcomeContext> replayed) {
        List<Optional<String>> sources = replayed.stream().filter(candidate -> isSameRow(row, candidate))
                .map(candidate -> Optional.ofNullable(candidate.getSourceBuyEntryId())).distinct().toList();
        return sources.size() == 1 ? sources.getFirst() : Optional.empty();
    }

    private static boolean isSameRow(TradeOutcomeEntity row, TradeOutcomeContext candidate) {
        return Objects.equals(row.getBuyDate(), candidate.getBuyDate())
                && row.getSellQuantity() != null && candidate.getSellQuantity() != null
                && DoubleUtil.equal(row.getSellQuantity(), candidate.getSellQuantity())
                && DoubleUtil.equal(row.getOriginalBuyPrice(), candidate.getOriginalBuyPrice());
    }
}
