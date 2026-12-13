package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.corporate.dto.SplitRatio;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.service.CorporateActionEffects;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.LotChargeAllocator;
import com.thiru.wealthlens.portfolio.service.SaleApportionment;
import com.thiru.wealthlens.portfolio.service.TradeOutcomeRecorder.MatchedLot;
import com.thiru.wealthlens.portfolio.service.rebuild.ReplayedHolding.BonusCredit;
import com.thiru.wealthlens.portfolio.service.rebuild.ReplayedHolding.DemergerCredit;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Replays a holding's trades in memory, by the trade path's rules and through its arithmetic ({@link SaleApportionment},
 * {@code LotChargeAllocator}): a buy makes a lot costing the engine's recorded figure when it has one, else the charge entered
 * ({@code PortfolioService.applyComputedCostBasis}); a sale takes its segment's lots FIFO from those available on its trade date.
 * The replay uses recorded charges and runs in memory (W-540d1a). A performed split, bonus or demerger uses the live arithmetic
 * ({@link CorporateActionEffects}) on the opening holding on its ex-date.
 * A demerger renames its parent lots and makes lots of the demerged stock, which can be sold from their credit date and inherit
 * the parent's acquisition date (W-540e1). An allotment transaction records the action's credit.
 */
public final class HoldingReplay {

    private HoldingReplay() {
    }

    public static ReplayedHolding replay(HoldingEntries entries) {
        return replay(entries, List.of());
    }

    /**
     * Replays a holding, adopting an unlinked demerger credit from the family's stored lots when the stored facts prove its
     * parent (W-540e2b D3).
     */
    public static ReplayedHolding replay(HoldingEntries entries, List<AssetEntity> storedLots) {
        History history = new History(entries, storedLots);
        for (TransactionEntity trade : entries.trades()) {
            history.applyActionsUpTo(trade.getTransactionDate());
            if (trade.getCorporateActionType() != null || trade.getTradeNature() == TradeNature.INTRADAY
                    || trade.getVoidedAt() != null) {
                continue;
            }
            if (trade.getTransactionType() == TransactionType.BUY) {
                history.lots.add(lotOf(trade, entries.computationOf(trade.getId())));
            } else {
                history.sell(trade);
            }
        }
        history.applyActionsUpTo(LocalDate.MAX);
        return new ReplayedHolding(history.lots, history.rowsBySale, history.refusedSales, history.bonusCredits,
                history.demergerCredits, history.refusedActions);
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

    /** The replay so far: its lots in the order they were made, each sale's rows, what each lot's sales took, the actions to come. */
    private static final class History implements SaleApportionment.LotFacts {

        private final HoldingEntries entries;
        private final List<AssetEntity> storedLots;
        private final List<AssetEntity> lots = new ArrayList<>();
        private final Map<String, List<TradeOutcomeContext>> rowsBySale = new LinkedHashMap<>();
        private final Map<String, String> refusedSales = new LinkedHashMap<>();
        private final List<BonusCredit> bonusCredits = new ArrayList<>();
        private final List<DemergerCredit> demergerCredits = new ArrayList<>();
        private final Map<String, String> refusedActions = new LinkedHashMap<>();
        private final Map<String, Map<String, Double>> takenByLot = new HashMap<>();
        private final Map<String, Double> buyPrices = new HashMap<>();
        private final Map<String, LocalDate> availableFromByLotId = new HashMap<>();
        private final Deque<ReplayedAction> pendingActions;

        private History(HoldingEntries entries, List<AssetEntity> storedLots) {
            this.entries = entries;
            this.storedLots = storedLots;
            this.pendingActions = new ArrayDeque<>(entries.actions());
            entries.trades().forEach(trade -> buyPrices.put(trade.getId(), trade.getPrice()));
        }

        /** Applies actions through {@code date}, before any trades of that date. */
        private void applyActionsUpTo(LocalDate date) {
            while (!pendingActions.isEmpty() && !pendingActions.peekFirst().action().getExDate().isAfter(date)) {
                apply(pendingActions.pollFirst());
            }
        }

        private void apply(ReplayedAction performed) {
            CorporateActionEntity action = performed.action();
            LocalDate exDate = action.getExDate();
            List<AssetEntity> reached = openLots()
                    .filter(lot -> Objects.equals(lot.getStockCode(), action.getStockCode()))
                    .filter(lot -> availableFrom(lot).isBefore(exDate))
                    .toList();
            if (reached.isEmpty()) {
                return;
            }
            switch (action.getType()) {
                case STOCK_SPLIT -> CorporateActionEffects.split(action, SplitRatio.parse(action.getRatio()), reached);
                case BONUS -> addBonus(performed, reached);
                case DEMERGER -> lots.addAll(demergedLots(performed, reached));
                default -> throw new IllegalArgumentException("A " + action.getType() + " is not replayed");
            }
        }

        /**
         * The lot a bonus makes, named by its allotment transaction as the stored lot is. Without one, it is named after the action,
         * so the comparison shows the stored lot and the replayed one apart rather than pairing them.
         */
        private void addBonus(ReplayedAction performed, List<AssetEntity> reached) {
            CorporateActionEntity action = performed.action();
            List<String> allotmentIds = performed.allotments().stream().map(TransactionEntity::getId).toList();
            String isin = performed.allotments().isEmpty() ? reached.getFirst().getIsin() : performed.allotments().getFirst().getIsin();
            AssetEntity lot = CorporateActionEffects.bonusLot(reached.getFirst(), action,
                    CorporateActionEffects.bonusQuantity(action, reached), isin, new ArrayList<>(allotmentIds));
            lot.setId(allotmentIds.isEmpty() ? "bonus " + action.getId() : allotmentIds.getFirst());
            lots.add(lot);
            bonusCredits.add(new BonusCredit(HoldingKey.of(lot), action.getId(), action.getAllotmentDate(),
                    lot.getQuantity().intValue(), allotmentIds.stream().findFirst(), lot.getSegment(), lot.getExchangeName()));
        }

        /**
         * The lots a demerger makes, each named by the allotment of its own parent: by {@code source_lot_id} where the stored
         * credit has one, or adopted from an unlinked credit the stored facts prove (W-540e2b D2, D3). Without one, a lot is
         * named after the action and its place, so the comparison shows the stored lot and the replayed one apart. An unlinked
         * credit that cannot be matched refuses the family, naming the action and the credit rows.
         */
        private List<AssetEntity> demergedLots(ReplayedAction performed, List<AssetEntity> reached) {
            CorporateActionEntity action = performed.action();
            List<CorporateActionEffects.DemergedLot> children = CorporateActionEffects.demerge(action, reached,
                    (parent, child, percentage) -> LotChargeAllocator.splitForDemerger(parent, child, percentage, this));
            LocalDate defaultCreditDate = Optional.ofNullable(action.getAllotmentDate()).orElse(action.getExDate());
            Optional<TransactionEntity>[] matched = matchDemergerCredits(action, children, performed.allotments());
            List<AssetEntity> lots = new ArrayList<>();
            for (int place = 0; place < children.size(); place++) {
                CorporateActionEffects.DemergedLot demerged = children.get(place);
                AssetEntity child = demerged.lot();
                Optional<TransactionEntity> allotment = matched[place];
                allotment.ifPresent(found -> child.setIsin(found.getIsin()));
                child.setId(allotment.map(TransactionEntity::getId).orElse("demerger " + action.getId() + " " + place));
                child.setBuyTransactionIds(new ArrayList<>(List.of(child.getId())));
                LocalDate creditDate = allotment.map(TransactionEntity::getTransactionDate).orElse(defaultCreditDate);
                availableFromByLotId.put(child.getId(), creditDate);
                lots.add(child);
                demergerCredits.add(new DemergerCredit(HoldingKey.of(child), action.getId(), demerged.sourceLotId(),
                        creditDate, child.getQuantity().intValue(), allotment.map(TransactionEntity::getId),
                        child.getSegment(), child.getExchangeName(), child.getStockName(), child.getPrice(),
                        child.getBrokerCharges(), child.getMiscCharges()));
            }
            return lots;
        }

        /** Each child's stored allotment: by its parent's id first, then an unlinked credit the stored facts prove (D3). */
        @SuppressWarnings("unchecked")
        private Optional<TransactionEntity>[] matchDemergerCredits(CorporateActionEntity action,
                List<CorporateActionEffects.DemergedLot> children, List<TransactionEntity> allotments) {
            Optional<TransactionEntity>[] matched = new Optional[children.size()];
            Arrays.fill(matched, Optional.empty());
            List<TransactionEntity> linked = allotments.stream().filter(allotment -> allotment.getSourceLotId() != null)
                    .collect(Collectors.toCollection(ArrayList::new));
            List<TransactionEntity> unlinked = allotments.stream().filter(allotment -> allotment.getSourceLotId() == null)
                    .collect(Collectors.toCollection(ArrayList::new));
            for (int place = 0; place < children.size(); place++) {
                String source = children.get(place).sourceLotId();
                Optional<TransactionEntity> found = linked.stream()
                        .filter(allotment -> Objects.equals(source, allotment.getSourceLotId())).findFirst();
                if (found.isPresent()) {
                    linked.remove(found.get());
                    matched[place] = found;
                }
            }
            List<Integer> open = new ArrayList<>();
            for (int place = 0; place < children.size(); place++) {
                if (matched[place].isEmpty()) {
                    open.add(place);
                }
            }
            if (unlinked.size() == 1 && open.size() == 1) {
                matched[open.getFirst()] = Optional.of(unlinked.removeFirst());
                open.clear();
            } else {
                for (TransactionEntity allotment : new ArrayList<>(unlinked)) {
                    Optional<Integer> adopted = adoptable(allotment, children, open);
                    adopted.ifPresent(place -> {
                        matched[place] = Optional.of(allotment);
                        open.remove(place);
                        unlinked.remove(allotment);
                    });
                }
            }
            if (!unlinked.isEmpty()) {
                List<String> ids = unlinked.stream().map(TransactionEntity::getId).sorted().toList();
                refusedActions.put(action.getId(), "demerger " + action.getId() + " credits " + ids
                        + " cannot be matched to a parent lot");
            }
            return matched;
        }

        /** An unlinked credit adopted by a stored fact: a sole remainder, a unique quantity, or a unique child acquisition date. */
        private Optional<Integer> adoptable(TransactionEntity allotment, List<CorporateActionEffects.DemergedLot> children,
                List<Integer> open) {
            List<Integer> byQuantity = open.stream()
                    .filter(place -> DoubleUtil.equal(allotment.getQuantity(), children.get(place).lot().getQuantity())).toList();
            if (byQuantity.size() == 1) {
                return Optional.of(byQuantity.getFirst());
            }
            LocalDate acquisition = storedChildAcquisitionDate(allotment.getId());
            if (acquisition != null) {
                List<Integer> byDate = open.stream()
                        .filter(place -> acquisition.equals(children.get(place).lot().getTransactionDate())).toList();
                if (byDate.size() == 1) {
                    return Optional.of(byDate.getFirst());
                }
            }
            return Optional.empty();
        }

        /** The acquisition date the stored child lot of this credit inherits from its parent, or null when it is not stored. */
        private LocalDate storedChildAcquisitionDate(String allotmentId) {
            return storedLots.stream().filter(lot -> lot.getBuyTransactionIds().contains(allotmentId))
                    .map(AssetEntity::getTransactionDate).findFirst().orElse(null);
        }

        /** Lots still holding shares, by date, then in the order they were made, as the live lot queries order them. */
        private Stream<AssetEntity> openLots() {
            return lots.stream()
                    .filter(lot -> !DoubleUtil.equal(0, lot.getQuantity()))
                    .sorted(Comparator.comparing(AssetEntity::getTransactionDate));
        }

        /** A demerger child's credit may come after its inherited acquisition date. */
        private LocalDate availableFrom(AssetEntity lot) {
            return availableFromByLotId.getOrDefault(lot.getId(), lot.getTransactionDate());
        }

        private void sell(TransactionEntity trade) {
            List<AssetEntity> eligible = openLots()
                    .filter(lot -> Objects.equals(lot.getStockCode(), trade.getStockCode()))
                    .filter(lot -> Objects.equals(lot.getSegment(), trade.getSegment()))
                    .filter(lot -> !availableFrom(lot).isAfter(trade.getTransactionDate()))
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
