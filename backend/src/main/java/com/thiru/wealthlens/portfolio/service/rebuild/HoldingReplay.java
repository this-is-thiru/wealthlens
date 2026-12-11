package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.SaleApportionment;
import com.thiru.wealthlens.portfolio.service.TradeOutcomeRecorder.MatchedLot;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Replays a holding's trades in memory, by the trade path's rules and through its arithmetic ({@link SaleApportionment},
 * {@code LotChargeAllocator}): a buy makes a lot costing the engine's recorded figure when it has one, else the charge entered
 * ({@code PortfolioService.applyComputedCostBasis}); a sale takes its segment's lots FIFO, bought on or before it. Nothing is
 * priced again and nothing is saved (W-540d1a), so a replay of a holding the trade path made gives back what is stored.
 */
public final class HoldingReplay {

    private HoldingReplay() {
    }

    public static ReplayedHolding replay(HoldingEntries entries) {
        History history = new History(entries);
        for (TransactionEntity trade : entries.trades()) {
            if (trade.getTransactionType() == TransactionType.BUY) {
                history.lots.add(lotOf(trade, entries.computationOf(trade.getId())));
            } else {
                history.sell(trade);
            }
        }
        return new ReplayedHolding(history.lots, history.rowsBySale, history.refusedSales);
    }

    /** The lot a buy makes, as {@code AssetRequest.asAsset} and the trade path's costing make it; its id is the buy's. */
    private static AssetEntity lotOf(TransactionEntity buy, Optional<ChargeComputation> computation) {
        AssetEntity lot = new AssetEntity();
        lot.setId(buy.getId());
        lot.setEmail(buy.getEmail());
        lot.setStockCode(buy.getStockCode());
        lot.setStockName(buy.getStockName());
        lot.setIsin(buy.getIsin());
        lot.setExchangeName(buy.getExchangeName());
        lot.setBrokerName(buy.getBrokerName());
        lot.setPrice(buy.getPrice());
        lot.setQuantity(buy.getQuantity());
        lot.setBrokerCharges(computation.filter(ChargeComputation::hasFigure).map(ChargeComputation::total)
                .orElse(buy.getBrokerCharges()));
        lot.setMiscCharges(buy.getMiscCharges());
        lot.setAssetType(buy.getAssetType());
        lot.setMaturityDate(buy.getMaturityDate());
        lot.setTransactionDate(buy.getTransactionDate());
        lot.setSegment(buy.getSegment());
        lot.setAccountHolderId(buy.getAccountHolderId());
        lot.setTransactionType(buy.getTransactionType());
        lot.getBuyTransactionIds().add(buy.getId());
        return lot;
    }

    /** A sale as the trade path receives it, from the trade that recorded it. */
    private static AssetRequest saleOf(TransactionEntity sale) {
        AssetRequest request = new AssetRequest();
        request.setEmail(sale.getEmail());
        request.setStockCode(sale.getStockCode());
        request.setStockName(sale.getStockName());
        request.setIsin(sale.getIsin());
        request.setExchangeName(sale.getExchangeName());
        request.setBrokerName(sale.getBrokerName());
        request.setAssetType(sale.getAssetType());
        request.setAccountHolderId(sale.getAccountHolderId());
        request.setSegment(sale.getSegment());
        request.setPrice(sale.getPrice());
        request.setQuantity(sale.getQuantity());
        request.setTransactionDate(sale.getTransactionDate());
        request.setTransactionType(sale.getTransactionType());
        request.setBrokerCharges(sale.getBrokerCharges());
        request.setMiscCharges(sale.getMiscCharges());
        return request;
    }

    /** The replay so far: its lots in the order they were made, each sale's rows, and what each lot's sales took. */
    private static final class History implements SaleApportionment.LotFacts {

        private final HoldingEntries entries;
        private final List<AssetEntity> lots = new ArrayList<>();
        private final Map<String, List<TradeOutcomeContext>> rowsBySale = new LinkedHashMap<>();
        private final Map<String, String> refusedSales = new LinkedHashMap<>();
        private final Map<String, Map<String, Double>> takenByLot = new HashMap<>();
        private final Map<String, Double> buyPrices = new HashMap<>();

        private History(HoldingEntries entries) {
            this.entries = entries;
            entries.trades().forEach(trade -> buyPrices.put(trade.getId(), trade.getPrice()));
        }

        private void sell(TransactionEntity trade) {
            List<AssetEntity> eligible = lots.stream()
                    .filter(lot -> Objects.equals(lot.getSegment(), trade.getSegment()))
                    .filter(lot -> !lot.getTransactionDate().isAfter(trade.getTransactionDate()))
                    .filter(lot -> !DoubleUtil.equal(0, lot.getQuantity()))
                    .toList();
            double held = eligible.stream().mapToDouble(AssetEntity::getQuantity).sum();
            double sold = trade.getQuantity();
            if (eligible.isEmpty() || held < sold && !DoubleUtil.equal(held, sold)) {
                refusedSales.put(trade.getId(), held + " " + trade.getSegment() + " held on " + trade.getTransactionDate()
                        + ", " + sold + " sold");
                return;
            }
            List<MatchedLot> matched = SaleApportionment.match(eligible, sold, trade.getId());
            List<TradeOutcomeContext> rows = SaleApportionment.rows(trade.getEmail(), saleOf(trade), trade.getId(), matched,
                    entries.computationOf(trade.getId()), this);
            rows.forEach(row -> row.getBuyChargeBreakup().forEach((code, amount) ->
                    takenByLot.computeIfAbsent(row.getSourceBuyLotId(), id -> new LinkedHashMap<>()).merge(code, amount, TMoney::add)));
            rowsBySale.put(trade.getId(), rows);
        }

        @Override
        public Map<String, Double> buyBreakup(AssetEntity lot) {
            if (lot.getBuyChargeBreakup() != null && !lot.getBuyChargeBreakup().isEmpty()) {
                return lot.getBuyChargeBreakup();
            }
            return entries.chargeOf(lot.getId()).map(UserChargeEntity::getAmountByCode).orElseGet(Map::of);
        }

        @Override
        public Map<String, Double> buyChargesTaken(AssetEntity lot) {
            return Map.copyOf(takenByLot.getOrDefault(lot.getId(), Map.of()));
        }

        @Override
        public double originalBuyPrice(AssetEntity lot) {
            return buyPrices.getOrDefault(lot.getId(), lot.getPrice());
        }
    }
}
