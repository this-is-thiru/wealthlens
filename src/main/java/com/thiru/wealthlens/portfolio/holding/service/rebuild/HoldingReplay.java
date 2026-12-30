package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.event.dto.SplitRatio;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionEffects;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline;
import com.thiru.wealthlens.portfolio.holding.dto.ShortSale;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingEntries.CustodyTransferEntry;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.ReplayedHolding.BonusCredit;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.ReplayedHolding.ConversionCredit;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.service.LotChargeAllocator;
import com.thiru.wealthlens.portfolio.trade.service.SaleApportionment;
import com.thiru.wealthlens.portfolio.trade.service.SaleShortfall;
import com.thiru.wealthlens.portfolio.trade.service.TradeOutcomeRecorder.MatchedLot;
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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Replays a holding's trades in memory, by the trade path's rules and through its arithmetic ({@link SaleApportionment},
 * {@code LotChargeAllocator}): a buy makes a lot costing the engine's recorded figure when it has one, else the charge entered
 * ({@code PortfolioService.applyComputedCostBasis}); a sale takes its segment's lots FIFO from those available on its trade date.
 * The replay uses recorded charges and runs in memory (W-540d1a). A performed split, bonus, demerger or conversion uses the live arithmetic
 * ({@link CorporateActionEffects}) on the opening holding on its ex-date.
 * A demerger renames its parent lots and makes lots of the demerged stock, which can be sold from their credit date and inherit
 * the parent's acquisition date (W-540e1). A conversion closes its source lots and makes target lots carrying the source's
 * acquisition date and cost (W-540i1). An allotment transaction records the action's credit.
 * A security movement that is not a trade is replayed beside the trades, by its credit date: a credit makes a lot dated that day
 * and priced at the cost it states, stamped {@code IPO} or {@code ESOP} on the sale rows that consume it (W-540h1). A
 * non-voided custody transfer debits the sender's source lots on its transfer date and credits the receiver's destination
 * lots with their original acquisition date, available for sale only from the transfer date (W-525b).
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
        applyEntries(history, entries, LocalDate.MAX, false);
        history.applyActionsUpTo(LocalDate.MAX);
        return new ReplayedHolding(history.lots, history.rowsBySale, history.refusedSales, history.bonusCredits,
                history.conversionCredits, history.refusedActions, history.refusedMovedLots, history.shortSales);
    }

    /** Replays through the checkpoint's actions, including that day's trades and movements for an end-of-day opening. */
    static ReplayedHolding beforeOpening(HoldingEntries entries, List<AssetEntity> storedLots, LocalDate date, boolean includeDay) {
        History history = new History(entries, storedLots);
        applyEntries(history, entries, date, includeDay);
        history.applyActionsUpTo(date);
        return new ReplayedHolding(history.lots, history.rowsBySale, history.refusedSales, history.bonusCredits,
                history.conversionCredits, history.refusedActions, history.refusedMovedLots, history.shortSales);
    }

    /**
     * Applies the holding's entries by date (W-540h1, W-574): on one date the replay takes credits (security movements and
     * incoming transfers), then trades in their own order, then debits and outward transfers. Each list keeps its own order, so a
     * trade's arrival order is never disturbed by a movement; a voided movement is ignored.
     */
    private static void applyEntries(History history, HoldingEntries entries, LocalDate through, boolean includeDay) {
        EntryTimeline timeline = new EntryTimeline(entries);
        while (timeline.hasNext()) {
            LocalDate date = timeline.nextDate();
            if (date.isAfter(through) || (!includeDay && date.equals(through))) {
                break;
            }
            history.applyActionsUpTo(date);
            timeline.applyCredits(history, date);
            timeline.applyTrades(history, date);
            timeline.applyAfterTrades(history, date);
        }
    }

    /** The holding's entries split by side and date, applied credits first, trades, then debits and outward transfers (W-574). */
    private static final class EntryTimeline {
        private final List<TransactionEntity> trades;
        private final List<SecurityMovementEntity> credits;
        private final List<SecurityMovementEntity> debits;
        private final List<CustodyTransferEntry> incoming;
        private final List<CustodyTransferEntry> outward;
        private int trade;
        private int credit;
        private int debit;
        private int inward;
        private int out;

        private EntryTimeline(HoldingEntries entries) {
            trades = entries.trades();
            Set<String> debitIds = entries.movements().stream()
                    .filter(movement -> movement.getDirection() == MovementDirection.DEBIT && !movement.isVoided())
                    .map(SecurityMovementEntity::getId).collect(Collectors.toSet());
            credits = movements(entries, MovementDirection.CREDIT, debitIds);
            debits = movements(entries, MovementDirection.DEBIT, debitIds);
            incoming = transfers(entries, false);
            outward = transfers(entries, true);
        }

        private static List<SecurityMovementEntity> movements(HoldingEntries entries, MovementDirection direction,
                                                              Set<String> debitIds) {
            return entries.movements().stream()
                    .filter(movement -> movement.getDirection() == direction && !movement.isVoided())
                    .filter(movement -> direction != MovementDirection.CREDIT || movement.getCounterpartyMovementId() == null
                            || !debitIds.contains(movement.getCounterpartyMovementId()))
                    .sorted(Comparator.comparing(SecurityMovementEntity::getMovementDate)
                            .thenComparing(SecurityMovementEntity::getId))
                    .toList();
        }

        private static List<CustodyTransferEntry> transfers(HoldingEntries entries, boolean outgoing) {
            return entries.custodyTransfers().stream()
                    .filter(entry -> entry.outgoing() == outgoing)
                    .sorted(Comparator.comparing((CustodyTransferEntry entry) -> entry.transfer().getTransferDate())
                            .thenComparing(entry -> entry.transfer().getId()))
                    .toList();
        }

        private boolean hasNext() {
            return trade < trades.size() || credit < credits.size() || debit < debits.size()
                    || inward < incoming.size() || out < outward.size();
        }

        private LocalDate nextDate() {
            LocalDate next = trade < trades.size() ? trades.get(trade).getTransactionDate() : null;
            if (credit < credits.size()) {
                next = earlier(next, credits.get(credit).getMovementDate());
            }
            if (debit < debits.size()) {
                next = earlier(next, debits.get(debit).getMovementDate());
            }
            if (inward < incoming.size()) {
                next = earlier(next, incoming.get(inward).transfer().getTransferDate());
            }
            if (out < outward.size()) {
                next = earlier(next, outward.get(out).transfer().getTransferDate());
            }
            return next;
        }

        private void applyCredits(History history, LocalDate date) {
            while (credit < credits.size() && !credits.get(credit).getMovementDate().isAfter(date)) {
                history.applyMovement(credits.get(credit++));
            }
            while (inward < incoming.size() && !incoming.get(inward).transfer().getTransferDate().isAfter(date)) {
                history.applyCustodyTransfer(incoming.get(inward++));
            }
        }

        private void applyTrades(History history, LocalDate date) {
            while (trade < trades.size() && trades.get(trade).getTransactionDate().equals(date)) {
                history.applyTrade(trades.get(trade++));
            }
        }

        private void applyAfterTrades(History history, LocalDate date) {
            while (debit < debits.size() && !debits.get(debit).getMovementDate().isAfter(date)) {
                history.applyMovement(debits.get(debit++));
            }
            while (out < outward.size() && !outward.get(out).transfer().getTransferDate().isAfter(date)) {
                history.applyCustodyTransfer(outward.get(out++));
            }
        }

        private static LocalDate earlier(LocalDate next, LocalDate date) {
            return next == null || date.isBefore(next) ? date : next;
        }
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
        request.setCorporateActionType(sale.getCorporateActionType());
        request.setBrokerCharges(sale.getBrokerCharges());
        request.setMiscCharges(sale.getMiscCharges());
        return request;
    }

    /** The lot a credit movement makes, named by the movement as the trade path names a buy's lot by its buy (W-540h1). */
    private static AssetEntity movementLot(SecurityMovementEntity movement) {
        AssetEntity lot = new AssetEntity();
        lot.setId(movement.getId());
        lot.setEmail(movement.getEmail());
        lot.setStockCode(movement.getStockCode());
        lot.setStockName(movement.getStockName());
        lot.setIsin(movement.getIsin());
        lot.setBrokerName(movement.getBrokerName());
        lot.setAssetType(movement.getAssetType());
        boolean gift = isGiftMovement(movement);
        if (movement.getReasonCode() == MovementReasonCode.ESOP_CREDIT
                && movement.getAllotmentOrTransferDate() == null) {
            throw new IllegalArgumentException("ESOP movement " + movement.getId() + " needs its allotment or transfer date");
        }
        if (gift && movement.getPreviousOwnerAcquisitionDate() == null) {
            throw new IllegalArgumentException("Gift movement " + movement.getId()
                    + " needs the previous owner's acquisition date");
        }
        lot.setTransactionDate(switch (movement.getReasonCode()) {
            case GIFT, FAMILY_TRANSFER -> movement.getPreviousOwnerAcquisitionDate();
            case ESOP_CREDIT -> movement.getAllotmentOrTransferDate();
            case OPENING_POSITION -> movement.getAcquisitionDate();
            default -> movement.getMovementDate();
        });
        lot.setAvailableFrom(movement.getMovementDate());
        lot.setCostEvidence(costEvidenceOf(movement));
        lot.setAcquisitionDateBound(acquisitionDateBoundOf(movement));
        lot.setPreviousOwnerAcquisition(movement.getPreviousOwnerAcquisition());
        lot.setQuantity(movement.getQuantity());
        lot.setPrice(unitCostOf(movement));
        lot.setBrokerCharges(movement.getCharges());
        lot.setMiscCharges(movement.getMiscCharges() == null ? 0.0 : movement.getMiscCharges());
        lot.setBuyChargeBreakup(movement.getBuyChargeBreakup() == null || movement.getBuyChargeBreakup().isEmpty() ? null
                : new LinkedHashMap<>(movement.getBuyChargeBreakup()));
        lot.setSegment(TradeSegment.DELIVERY);
        lot.setAccountHolderId(movement.getAccountHolderId());
        lot.setTransactionType(TransactionType.BUY);
        lot.getBuyTransactionIds().add(movement.getId());
        return lot;
    }

    private static boolean isGiftMovement(SecurityMovementEntity movement) {
        return movement.getReasonCode() == MovementReasonCode.GIFT
                || movement.getReasonCode() == MovementReasonCode.FAMILY_TRANSFER;
    }

    /** The credit's cost per share: zero for an unknown-cost opening, else the unit cost stated or total divided by quantity. */
    private static double unitCostOf(SecurityMovementEntity movement) {
        if (isUnknownCostOpening(movement)) {
            return 0.0;
        }
        return movement.statedUnitCost().orElseThrow();
    }

    private static boolean isUnknownCostOpening(SecurityMovementEntity movement) {
        return movement.getReasonCode() == MovementReasonCode.OPENING_POSITION
                && movement.getUnitCost() == null && movement.getTotalCost() == null;
    }

    private static CostEvidence costEvidenceOf(SecurityMovementEntity movement) {
        if (movement.getReasonCode() != MovementReasonCode.OPENING_POSITION) {
            return CostEvidence.COMPLETE;
        }
        return isUnknownCostOpening(movement) ? CostEvidence.UNKNOWN_COST : CostEvidence.STATED_OPENING;
    }

    private static AcquisitionDateBound acquisitionDateBoundOf(SecurityMovementEntity movement) {
        if (movement.getReasonCode() == MovementReasonCode.OPENING_POSITION
                && movement.getAcquisitionDateBound() != null) {
            return movement.getAcquisitionDateBound();
        }
        return AcquisitionDateBound.EXACT;
    }

    /** How the movement acquired the shares, for the row a later sale records (W-540h1). */
    private static Optional<AcquisitionMode> acquisitionOf(SecurityMovementEntity movement) {
        return switch (movement.getReasonCode()) {
            case IPO_CREDIT -> Optional.of(AcquisitionMode.IPO);
            case OPENING_POSITION -> Optional.of(movement.getAcquisitionMode());
            case ESOP_CREDIT -> Optional.of(AcquisitionMode.ESOP);
            case GIFT, FAMILY_TRANSFER -> Optional.of(AcquisitionMode.GIFT);
            default -> Optional.empty();
        };
    }

    /** The replay so far: its lots in the order they were made, each sale's rows, what each lot's sales took, the actions to come. */
    private static final class History implements SaleApportionment.LotFacts {
        private final HoldingEntries entries;
        private final List<AssetEntity> storedLots;
        private final List<AssetEntity> lots = new ArrayList<>();
        private final Map<String, List<TradeOutcomeContext>> rowsBySale = new LinkedHashMap<>();
        private final Map<String, String> refusedSales = new LinkedHashMap<>();
        private final List<ShortSale> shortSales = new ArrayList<>();
        private final List<BonusCredit> bonusCredits = new ArrayList<>();
        private final List<ConversionCredit> conversionCredits = new ArrayList<>();
        private final Map<String, String> refusedActions = new LinkedHashMap<>();
        private final Map<String, String> refusedMovedLots = new LinkedHashMap<>();
        private final Map<String, Map<String, Double>> takenByLot = new HashMap<>();
        private final Map<String, Double> buyPrices = new HashMap<>();
        private final Map<String, LocalDate> availableFromByLotId = new HashMap<>();
        private final Map<String, AcquisitionMode> acquisitionByLotId = new HashMap<>();
        private final Map<String, List<SecurityMovementEntity>> creditsByDebit = new LinkedHashMap<>();
        private final Deque<ReplayedAction> pendingActions;

        private History(HoldingEntries entries, List<AssetEntity> storedLots) {
            this.entries = entries;
            this.storedLots = storedLots;
            this.pendingActions = new ArrayDeque<>(entries.actions());
            entries.trades().forEach(trade -> buyPrices.put(trade.getId(), trade.getPrice()));
            entries.movements().forEach(movement -> movement.statedUnitCost()
                    .ifPresent(unitCost -> buyPrices.put(movement.getId(), unitCost)));
            for (SecurityMovementEntity movement : entries.movements()) {
                if (movement.getDirection() == MovementDirection.CREDIT && !movement.isVoided()
                        && movement.getCounterpartyMovementId() != null) {
                    creditsByDebit.computeIfAbsent(movement.getCounterpartyMovementId(), id -> new ArrayList<>())
                            .add(movement);
                }
            }
        }

        /** One trade: a buy makes a lot, a sale takes lots; an allotment, an intraday trade and a voided one make no lot. */
        private void applyTrade(TransactionEntity trade) {
            if (trade.getCorporateActionType() != null && trade.getTransactionType() == TransactionType.BUY
                    || trade.getTradeNature() == TradeNature.INTRADAY
                    || trade.getVoidedAt() != null) {
                return;
            }
            if (trade.getTransactionType() == TransactionType.BUY) {
                lots.add(lotOf(trade, entries.computationOf(trade.getId())));
            } else {
                sell(trade);
            }
        }

        /** One movement: a credit makes a lot; a gift debit reduces the giver's lots without a sale row (W-540h1, W-526). */
        private void applyMovement(SecurityMovementEntity movement) {
            if (movement.isVoided()) {
                return;
            }
            if (movement.getDirection() == MovementDirection.DEBIT) {
                applyDebitMovement(movement);
                return;
            }
            AssetEntity lot = movementLot(movement);
            lots.add(lot);
            availableFromByLotId.put(lot.getId(), movement.getMovementDate());
            acquisitionOf(movement).ifPresent(mode -> acquisitionByLotId.put(lot.getId(), mode));
        }

        private void applyDebitMovement(SecurityMovementEntity movement) {
            List<SecurityMovementEntity> linked = creditsByDebit.getOrDefault(movement.getId(), List.of());
            if (!linked.isEmpty()) {
                applyLinkedDebit(movement, linked);
                return;
            }
            List<AssetEntity> candidates = openLots()
                    .filter(lot -> Objects.equals(lot.getStockCode(), movement.getStockCode()))
                    .filter(lot -> Objects.equals(lot.getBrokerName(), movement.getBrokerName()))
                    .filter(lot -> lot.getSegment() == TradeSegment.DELIVERY)
                    .filter(lot -> !availableFrom(lot).isAfter(movement.getMovementDate()))
                    .toList();
            double held = candidates.stream().mapToDouble(AssetEntity::getQuantity).sum();
            if (held < movement.getQuantity() && !DoubleUtil.equal(held, movement.getQuantity())) {
                refusedMovedLots.put(movement.getId(), "Gift movement " + movement.getId() + " exceeds the giver's holding of "
                        + movement.getStockCode());
                return;
            }
            double remaining = movement.getQuantity();
            for (AssetEntity lot : candidates) {
                if (remaining <= 0 || DoubleUtil.equal(remaining, 0)) {
                    break;
                }
                double take = remaining >= lot.getQuantity() || DoubleUtil.equal(remaining, lot.getQuantity())
                        ? lot.getQuantity() : remaining;
                lot.setQuantity(lot.getQuantity() - take);
                remaining -= take;
            }
        }

        private void applyLinkedDebit(SecurityMovementEntity movement, List<SecurityMovementEntity> credits) {
            if (!validLinkedDebit(movement, credits)) {
                return;
            }
            for (SecurityMovementEntity credit : credits) {
                AssetEntity source = lots.stream()
                        .filter(lot -> Objects.equals(credit.getCounterpartyLotId(), lot.getId())).findFirst().orElseThrow();
                source.setQuantity(source.getQuantity() - credit.getQuantity());
                source.setBrokerCharges(TMoney.scale(source.getBrokerCharges() - credit.getCharges()));
                double misc = credit.getMiscCharges() == null ? 0.0 : credit.getMiscCharges();
                source.setMiscCharges(TMoney.scale(source.getMiscCharges() - misc));
                if (credit.getBuyChargeBreakup() != null && !credit.getBuyChargeBreakup().isEmpty()) {
                    Map<String, Double> base = sourceBreakup(source);
                    if (!base.isEmpty()) {
                        source.setBuyChargeBreakup(subtractBreakup(base, credit.getBuyChargeBreakup()));
                    }
                }
            }
        }

        private boolean validLinkedDebit(SecurityMovementEntity movement, List<SecurityMovementEntity> credits) {
            double credited = credits.stream().mapToDouble(SecurityMovementEntity::getQuantity).sum();
            if (movement.getQuantity() > credited && !DoubleUtil.equal(movement.getQuantity(), credited)) {
                refuseGift(movement, "records " + movement.getQuantity() + " but its credits cover " + credited);
                return false;
            }
            Map<String, Double> needed = new LinkedHashMap<>();
            for (SecurityMovementEntity credit : credits) {
                String sourceId = credit.getCounterpartyLotId();
                if (sourceId == null) {
                    refuseGift(movement, "has a credit that names no giver lot");
                    return false;
                }
                needed.merge(sourceId, credit.getQuantity(), Double::sum);
            }
            for (Map.Entry<String, Double> entry : needed.entrySet()) {
                Optional<AssetEntity> source = lots.stream()
                        .filter(lot -> Objects.equals(entry.getKey(), lot.getId())).findFirst();
                if (source.isEmpty()) {
                    refuseGift(movement, "names giver lot " + entry.getKey() + " the replay does not hold");
                    return false;
                }
                double held = source.get().getQuantity();
                if (held < entry.getValue() && !DoubleUtil.equal(held, entry.getValue())) {
                    refuseGift(movement, "takes " + entry.getValue() + " from lot " + entry.getKey()
                            + " which holds " + held);
                    return false;
                }
            }
            return true;
        }

        private void refuseGift(SecurityMovementEntity movement, String reason) {
            refusedMovedLots.put(movement.getId(), "Gift movement " + movement.getId() + " " + reason);
        }

        /** One custody transfer: outward debits the sender's source lots, inward credits the receiver's lots (W-525b). */
        private void applyCustodyTransfer(CustodyTransferEntry entry) {
            if (entry.outgoing()) {
                applyOutwardTransfer(entry);
            } else {
                applyInwardTransfer(entry);
            }
        }

        private void applyOutwardTransfer(CustodyTransferEntry entry) {
            CustodyTransferEntity transfer = entry.transfer();
            List<AssetEntity> sources = new ArrayList<>();
            for (CustodyTransferLotEntity link : entry.lots()) {
                Optional<AssetEntity> source = lots.stream()
                        .filter(lot -> Objects.equals(link.getSourceLotId(), lot.getId()))
                        .findFirst();
                if (source.isEmpty()) {
                    refusedMovedLots.put(transfer.getId(), "Custody transfer " + transfer.getId() + " names source lot "
                            + link.getSourceLotId() + " the replay does not hold");
                    return;
                }
                if (source.get().getQuantity() < link.getMovedQuantity()
                        && !DoubleUtil.equal(source.get().getQuantity(), link.getMovedQuantity())) {
                    refusedMovedLots.put(transfer.getId(), "Custody transfer " + transfer.getId() + " moves "
                            + link.getMovedQuantity() + " from lot " + link.getSourceLotId() + " which holds "
                            + source.get().getQuantity());
                    return;
                }
                sources.add(source.get());
            }
            for (int i = 0; i < entry.lots().size(); i++) {
                CustodyTransferLotEntity link = entry.lots().get(i);
                AssetEntity source = sources.get(i);
                source.setQuantity(source.getQuantity() - link.getMovedQuantity());
                source.setBrokerCharges(TMoney.scale(source.getBrokerCharges() - link.getAllocatedBrokerCharges()));
                source.setMiscCharges(TMoney.scale(source.getMiscCharges() - link.getAllocatedMiscCharges()));
                if (link.getBuyChargeBreakup() != null && !link.getBuyChargeBreakup().isEmpty()) {
                    Map<String, Double> base = sourceBreakup(source);
                    if (!base.isEmpty()) {
                        source.setBuyChargeBreakup(subtractBreakup(base, link.getBuyChargeBreakup()));
                    }
                }
            }
        }

        private Map<String, Double> sourceBreakup(AssetEntity source) {
            if (source.getBuyChargeBreakup() != null && !source.getBuyChargeBreakup().isEmpty()) {
                return source.getBuyChargeBreakup();
            }
            return entries.chargeOf(source.getId()).map(UserChargeEntity::getAmountByCode).orElseGet(Map::of);
        }

        private void applyInwardTransfer(CustodyTransferEntry entry) {
            CustodyTransferEntity transfer = entry.transfer();
            for (CustodyTransferLotEntity link : entry.lots()) {
                AssetEntity lot = transferredLot(transfer, link);
                lots.add(lot);
                availableFromByLotId.put(lot.getId(), transfer.getTransferDate());
                if (link.getAcquisitionMode() != null) {
                    acquisitionByLotId.put(lot.getId(), link.getAcquisitionMode());
                }
            }
        }

        /** The receiver's lot, carrying the moved facts and the stored lineage not kept on the transfer link. */
        private AssetEntity transferredLot(CustodyTransferEntity transfer, CustodyTransferLotEntity link) {
            AssetEntity lot = new AssetEntity();
            lot.setId(link.getDestinationLotId());
            lot.setEmail(transfer.getEmail());
            lot.setStockCode(transfer.getStockCode());
            lot.setStockName(transfer.getStockName());
            lot.setIsin(transfer.getIsin());
            lot.setBrokerName(transfer.getToBroker());
            lot.setAssetType(transfer.getAssetType());
            lot.setPrice(link.getUnitCost());
            lot.setQuantity(link.getMovedQuantity());
            lot.setBrokerCharges(link.getAllocatedBrokerCharges());
            lot.setMiscCharges(link.getAllocatedMiscCharges());
            lot.setBuyChargeBreakup(link.getBuyChargeBreakup() == null ? null
                    : new LinkedHashMap<>(link.getBuyChargeBreakup()));
            lot.setSegment(TradeSegment.DELIVERY);
            lot.setAccountHolderId(transfer.getAccountHolderId());
            lot.setTransactionType(TransactionType.BUY);
            lot.setTransactionDate(link.getOriginalAcquisitionDate());
            lot.setAvailableFrom(transfer.getTransferDate());
            lot.setCorporateActions(link.getCorporateActions() == null ? new ArrayList<>()
                    : new ArrayList<>(link.getCorporateActions()));
            lot.setBuyTransactionIds(new ArrayList<>(List.of(link.getDestinationLotId())));
            storedLots.stream().filter(stored -> Objects.equals(link.getDestinationLotId(), stored.getId()))
                    .findFirst().ifPresent(stored -> {
                        lot.setExchangeName(stored.getExchangeName());
                        lot.setMaturityDate(stored.getMaturityDate());
                        lot.setCorporateActionType(stored.getCorporateActionType());
                    });
            return lot;
        }

        private static Map<String, Double> subtractBreakup(Map<String, Double> original, Map<String, Double> moved) {
            Map<String, Double> remaining = new LinkedHashMap<>();
            original.forEach((code, amount) -> remaining.put(code,
                    TMoney.scale((amount == null ? 0.0 : amount) - moved.getOrDefault(code, 0.0))));
            return remaining;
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
                case MERGER, CONSOLIDATION_WITH_CASH, SCHEME_MERGER, SEGREGATED_PORTFOLIO ->
                        lots.addAll(convertedLots(performed, reached));
                case RIGHTS_ENTITLEMENT, PARTLY_PAID_CALL -> lots.addAll(convertedLots(performed, reached));
                case RIGHTS_ENTITLEMENT_LAPSE -> CorporateActionEffects.lapse(action, reached);
                case BOND_FACE_VALUE_REDUCTION -> CorporateActionEffects.record(action, reached);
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
            List<CorporateActionEffects.ConvertedLot> children = CorporateActionEffects.demerge(action, reached,
                    (parent, child, percentage) -> LotChargeAllocator.splitForDemerger(parent, child, percentage, this));
            return creditedLots(action, children, performed.allotments(), "demerger");
        }

        /**
         * The lots a conversion makes (W-540i1), each named by the allotment of its own source lot as a demerger's child is: by
         * {@code source_lot_id} where the stored credit has one, or adopted from an unlinked credit the stored facts prove.
         */
        private List<AssetEntity> convertedLots(ReplayedAction performed, List<AssetEntity> reached) {
            CorporateActionEntity action = performed.action();
            Map<String, PreviousOwnerAcquisition> mergerRouteBySourceId = action.getType() == CorporateActionType.MERGER
                    ? mergerRoutesOf(reached) : Map.of();
            List<CorporateActionEffects.ConvertedLot> converted = CorporateActionEffects.convert(action, reached, performed.legs(),
                    (source, target, sharePercent) -> LotChargeAllocator.carryRemainingShare(source, target, sharePercent, this));
            if (action.getType() == CorporateActionType.MERGER) {
                converted.forEach(item -> item.lot().setPreviousOwnerAcquisition(
                        mergerRouteBySourceId.getOrDefault(item.sourceLotId(), PreviousOwnerAcquisition.UNSTATED)));
            }
            return creditedLots(action, converted, performed.allotments(), action.getType().name().toLowerCase(Locale.ROOT));
        }

        private Map<String, PreviousOwnerAcquisition> mergerRoutesOf(List<AssetEntity> reached) {
            Map<String, PreviousOwnerAcquisition> routes = new HashMap<>();
            for (AssetEntity source : reached) {
                String sourceId = source.getBuyTransactionIds() == null || source.getBuyTransactionIds().isEmpty()
                        ? source.getId() : source.getBuyTransactionIds().getFirst();
                routes.putIfAbsent(sourceId, mergerRouteOf(source));
            }
            return routes;
        }

        private PreviousOwnerAcquisition mergerRouteOf(AssetEntity source) {
            AcquisitionMode mode = acquisitionByLotId.get(source.getId());
            CorporateActionType ca = source.getCorporateActionType();
            if (mode == AcquisitionMode.IPO || ca == CorporateActionType.BONUS || ca == CorporateActionType.DEMERGER) {
                return PreviousOwnerAcquisition.ALLOTMENT;
            }
            if (ca == CorporateActionType.MERGER) {
                return source.getPreviousOwnerAcquisition() != null
                        ? source.getPreviousOwnerAcquisition() : PreviousOwnerAcquisition.UNSTATED;
            }
            if (ca == null && mode == null) {
                // A nil line is a tax levied that rounded to nothing, so the purchase was on an exchange all the same (D-1633)
                if (sourceBreakup(source).containsKey(CapitalGainsSummaryService.STT)) {
                    return PreviousOwnerAcquisition.ON_EXCHANGE;
                }
            }
            return PreviousOwnerAcquisition.UNSTATED;
        }

        /** Each converted lot named and dated by its stored allotment, or after the action and its place when none is stored. */
        private List<AssetEntity> creditedLots(CorporateActionEntity action, List<CorporateActionEffects.ConvertedLot> converted,
                                               List<TransactionEntity> allotments, String label) {
            LocalDate defaultCreditDate = Optional.ofNullable(action.getAllotmentDate()).orElse(action.getExDate());
            Optional<TransactionEntity>[] matched = matchCredits(action, converted, allotments, label);
            List<AssetEntity> lots = new ArrayList<>();
            for (int place = 0; place < converted.size(); place++) {
                CorporateActionEffects.ConvertedLot source = converted.get(place);
                AssetEntity lot = source.lot();
                Optional<TransactionEntity> allotment = matched[place];
                if (lot.getIsin() == null) {
                    allotment.ifPresent(found -> lot.setIsin(found.getIsin()));
                }
                lot.setId(allotment.map(TransactionEntity::getId).orElse(label + " " + action.getId() + " " + place));
                lot.setBuyTransactionIds(new ArrayList<>(List.of(lot.getId())));
                LocalDate creditDate = allotment.map(TransactionEntity::getTransactionDate).orElse(defaultCreditDate);
                lot.setAvailableFrom(creditDate);
                availableFromByLotId.put(lot.getId(), creditDate);
                lots.add(lot);
                conversionCredits.add(new ConversionCredit(HoldingKey.of(lot), action.getId(), source.sourceLotId(),
                        creditDate, lot.getQuantity(), allotment.map(TransactionEntity::getId),
                        lot.getSegment(), lot.getExchangeName(), lot.getStockName(), lot.getPrice(),
                        lot.getBrokerCharges(), lot.getMiscCharges(), lot.getIsin()));
            }
            return lots;
        }

        /** Each converted lot's stored allotment: by its source's id first, then an unlinked credit the stored facts prove (D3). */
        @SuppressWarnings("unchecked")
        private Optional<TransactionEntity>[] matchCredits(CorporateActionEntity action,
                List<CorporateActionEffects.ConvertedLot> converted, List<TransactionEntity> allotments, String label) {
            Optional<TransactionEntity>[] matched = new Optional[converted.size()];
            Arrays.fill(matched, Optional.empty());
            List<TransactionEntity> linked = allotments.stream().filter(allotment -> allotment.getSourceLotId() != null)
                    .collect(Collectors.toCollection(ArrayList::new));
            List<TransactionEntity> unlinked = allotments.stream().filter(allotment -> allotment.getSourceLotId() == null)
                    .collect(Collectors.toCollection(ArrayList::new));
            for (int place = 0; place < converted.size(); place++) {
                String source = converted.get(place).sourceLotId();
                String stockCode = converted.get(place).lot().getStockCode();
                Optional<TransactionEntity> found = linked.stream()
                        .filter(allotment -> Objects.equals(source, allotment.getSourceLotId())
                                && Objects.equals(stockCode, allotment.getStockCode())).findFirst();
                if (found.isPresent()) {
                    linked.remove(found.get());
                    matched[place] = found;
                }
            }
            List<Integer> open = new ArrayList<>();
            for (int place = 0; place < converted.size(); place++) {
                if (matched[place].isEmpty()) {
                    open.add(place);
                }
            }
            if (unlinked.size() == 1 && open.size() == 1) {
                matched[open.getFirst()] = Optional.of(unlinked.removeFirst());
                open.clear();
            } else {
                for (TransactionEntity allotment : new ArrayList<>(unlinked)) {
                    Optional<Integer> adopted = adoptable(allotment, converted, open);
                    adopted.ifPresent(place -> {
                        matched[place] = Optional.of(allotment);
                        open.remove(place);
                        unlinked.remove(allotment);
                    });
                }
            }
            if (!unlinked.isEmpty()) {
                List<String> ids = unlinked.stream().map(TransactionEntity::getId).sorted().toList();
                refusedActions.put(action.getId(), label + " " + action.getId() + " credits " + ids
                        + " cannot be matched to a parent lot");
            }
            return matched;
        }

        /** An unlinked credit adopted by a stored fact: a sole remainder, a unique quantity, or a unique child acquisition date. */
        private Optional<Integer> adoptable(TransactionEntity allotment, List<CorporateActionEffects.ConvertedLot> children,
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

        /** A demerger child's or movement's arrival may come after its inherited acquisition date (W-574). */
        private LocalDate availableFrom(AssetEntity lot) {
            if (lot.getAvailableFrom() != null) {
                return lot.getAvailableFrom();
            }
            return availableFromByLotId.getOrDefault(lot.getId(), lot.getTransactionDate());
        }

        private List<AssetEntity> eligibleLots(TransactionEntity trade, Optional<LocalDate> cutoff) {
            return openLots()
                    .filter(lot -> Objects.equals(lot.getStockCode(), trade.getStockCode()))
                    .filter(lot -> Objects.equals(lot.getSegment(), trade.getSegment()))
                    .filter(lot -> !availableFrom(lot).isAfter(trade.getTransactionDate()))
                    .filter(lot -> cutoff.isEmpty() || !availableFrom(lot).isBefore(cutoff.get()))
                    .toList();
        }

        private void sell(TransactionEntity trade) {
            Map<String, Reservation> reserved = futureReservations(trade.getTransactionDate());
            Map<String, AssetEntity> copies = new HashMap<>();
            Map<String, Reservation> lotReservations = new HashMap<>();
            Map<String, Double> wholeQuantities = new HashMap<>();
            List<AssetEntity> eligible = new ArrayList<>();
            var gaps = entries.blockingGaps().getOrDefault(HoldingKey.of(trade), List.of());
            for (AssetEntity lot : eligibleLots(trade, CoverageTimeline.lastBlockingDayBefore(gaps, trade.getTransactionDate()))) {
                wholeQuantities.put(lot.getId(), lot.getQuantity());
                Reservation reservation = reserved.get(lot.getId());
                if (reservation == null) {
                    eligible.add(lot);
                    continue;
                }
                double available = lot.getQuantity() - reservation.quantity;
                if (available <= 0 || DoubleUtil.equal(available, 0)) {
                    continue;
                }
                AssetEntity copy = saleCopy(lot, available,
                        TMoney.scale(Math.max(0, lot.getBrokerCharges() - reservation.brokerCharges)),
                        TMoney.scale(Math.max(0, lot.getMiscCharges() - reservation.miscCharges)),
                        reducedBreakup(buyBreakup(lot), reservation.breakup));
                eligible.add(copy);
                copies.put(copy.getId(), lot);
                lotReservations.put(lot.getId(), reservation);
            }
            double held = eligible.stream().mapToDouble(AssetEntity::getQuantity).sum();
            double sold = trade.getQuantity();
            if (eligible.isEmpty() || held < sold && !DoubleUtil.equal(held, sold)) {
                var gap = CoverageTimeline.blockingGapBefore(gaps, trade.getTransactionDate());
                String reason = gap.map(range -> new SaleShortfall(trade.getTransactionDate(), held, sold, gap).heldReason())
                        .orElseGet(() -> held + " " + trade.getSegment() + " held on " + trade.getTransactionDate()
                                + ", " + sold + " sold");
                refusedSales.put(trade.getId(), reason);
                shortSales.add(new ShortSale(trade.getId(), trade.getStockCode(), trade.getBrokerName(), trade.getTransactionDate(), held, sold, null));
                return;
            }
            List<MatchedLot> matched = SaleApportionment.match(eligible, sold, trade.getId());
            List<SaleChargeShares> shares = saleChargeShares(matched, copies, lotReservations, wholeQuantities);
            List<TradeOutcomeContext> rows = SaleApportionment.rows(trade.getEmail(), saleOf(trade), trade.getId(), matched,
                    entries.computationOf(trade.getId()), this);
            applySaleCharges(matched, rows, shares);
            rows.forEach(row -> Optional.ofNullable(acquisitionByLotId.get(row.getSourceBuyLotId()))
                    .ifPresent(row::setAcquisitionMode));
            rows.forEach(row -> row.getBuyChargeBreakup().forEach((code, amount) ->
                    takenByLot.computeIfAbsent(row.getSourceBuyLotId(), id -> new LinkedHashMap<>()).merge(code, amount, TMoney::add)));
            syncCopies(copies, matched);
            rowsBySale.put(trade.getId(), rows);
        }

        private List<SaleChargeShares> saleChargeShares(List<MatchedLot> matched, Map<String, AssetEntity> copies,
                                                        Map<String, Reservation> lotReservations,
                                                        Map<String, Double> wholeQuantities) {
            List<SaleChargeShares> shares = new ArrayList<>();
            for (MatchedLot matchedLot : matched) {
                AssetEntity original = copies.getOrDefault(matchedLot.asset().getId(), matchedLot.asset());
                Reservation reservation = lotReservations.get(original.getId());
                Double wholeQuantity = wholeQuantities.get(original.getId());
                shares.add(chargeShareOf(original, reservation, matchedLot,
                        wholeQuantity == null ? matchedLot.originalQuantity() : wholeQuantity));
            }
            return shares;
        }

        private SaleChargeShares chargeShareOf(AssetEntity original, Reservation reservation, MatchedLot matched,
                                               double wholeQuantity) {
            double sold = matched.quantity();
            double available = matched.originalQuantity();
            double broker = saleChargeShare(TMoney.scale(Math.max(0.0,
                            original.getBrokerCharges() - original.getAllocatedBuyCharges())),
                    reservation == null ? 0.0 : reservation.brokerCharges, sold, wholeQuantity, available);
            double misc = saleChargeShare(TMoney.scale(Math.max(0.0,
                            original.getMiscCharges() - original.getAllocatedBuyMiscCharges())),
                    reservation == null ? 0.0 : reservation.miscCharges, sold, wholeQuantity, available);
            Map<String, Double> breakup = new LinkedHashMap<>();
            Map<String, Double> taken = takenByLot.getOrDefault(original.getId(), Map.of());
            Map<String, Double> reserved = reservation == null ? Map.of() : reservation.breakup;
            buyBreakup(original).forEach((code, amount) -> {
                double whole = TMoney.scale(Math.max(0.0, (amount == null ? 0.0 : amount) - taken.getOrDefault(code, 0.0)));
                breakup.put(code, saleChargeShare(whole, reserved.getOrDefault(code, 0.0), sold, wholeQuantity, available));
            });
            return new SaleChargeShares(broker, misc, breakup, original.getAllocatedBuyCharges(),
                    original.getAllocatedBuyMiscCharges());
        }

        private static double saleChargeShare(double wholeRemaining, double reserved, double sold, double wholeQuantity,
                                              double available) {
            double unreserved = Math.max(0.0, TMoney.scale(wholeRemaining - reserved));
            if (available <= 0 || sold >= available || DoubleUtil.equal(sold, available)) {
                return unreserved;
            }
            if (wholeQuantity <= 0) {
                return 0.0;
            }
            return Math.min(TMoney.scale(wholeRemaining * sold / wholeQuantity), unreserved);
        }

        private static void applySaleCharges(List<MatchedLot> matched, List<TradeOutcomeContext> rows,
                                             List<SaleChargeShares> shares) {
            for (int i = 0; i < matched.size(); i++) {
                MatchedLot matchedLot = matched.get(i);
                TradeOutcomeContext row = rows.get(i);
                SaleChargeShares share = shares.get(i);
                AssetEntity asset = matchedLot.asset();
                asset.setAllocatedBuyCharges(TMoney.add(share.allocatedBeforeBroker(), share.brokerCharges()));
                asset.setAllocatedBuyMiscCharges(TMoney.add(share.allocatedBeforeMisc(), share.miscCharges()));
                row.setBuyBrokerCharges(share.brokerCharges());
                row.setBuyMiscCharges(share.miscCharges());
                row.setBuyChargeBreakup(share.breakup());
                if (asset.getCostEvidence() == CostEvidence.UNKNOWN_COST) {
                    row.setTotalBuyValue(0.0);
                    row.setNetProfit(0.0);
                    row.setProfitPercentage(0.0);
                } else {
                    double totalBuyValue = TMoney.scale(asset.getPrice() * matchedLot.quantity() + share.brokerCharges()
                            + share.miscCharges());
                    row.setTotalBuyValue(totalBuyValue);
                    double netProfit = TMoney.scale(row.getTotalSellValue() - totalBuyValue);
                    row.setNetProfit(netProfit);
                    row.setProfitPercentage(totalBuyValue > 0 ? (netProfit / totalBuyValue) * 100 : 0.0);
                }
            }
        }

        private record SaleChargeShares(double brokerCharges, double miscCharges, Map<String, Double> breakup,
                                        double allocatedBeforeBroker, double allocatedBeforeMisc) {
        }

        /**
         * Outward transfers on or after a sale reserve their moved quantity and charges on the source lot, converting units
         * back through any splits between the sale and the transfer (W-525b).
         */
        private Map<String, Reservation> futureReservations(LocalDate saleDate) {
            Map<String, Reservation> reserved = new HashMap<>();
            for (CustodyTransferEntry entry : entries.custodyTransfers()) {
                LocalDate transferDate = entry.transfer().getTransferDate();
                if (!entry.outgoing() || transferDate == null || transferDate.isBefore(saleDate)) {
                    continue;
                }
                reserveOutwardTransfer(entry, saleDate, transferDate, reserved);
            }
            for (SecurityMovementEntity debit : entries.movements()) {
                if (debit.getDirection() != MovementDirection.DEBIT || debit.isVoided() || debit.getMovementDate() == null
                        || debit.getMovementDate().isBefore(saleDate)) {
                    continue;
                }
                reserveGiftDebit(debit, saleDate, reserved);
            }
            return reserved;
        }

        private void reserveOutwardTransfer(CustodyTransferEntry entry, LocalDate saleDate, LocalDate transferDate,
                                            Map<String, Reservation> reserved) {
            for (CustodyTransferLotEntity link : entry.lots()) {
                Reservation reservation = reserved.computeIfAbsent(link.getSourceLotId(), id -> new Reservation());
                reservation.quantity += quantityBeforeSplits(link.getMovedQuantity(), entry.transfer().getStockCode(),
                        saleDate, transferDate);
                reservation.brokerCharges += link.getAllocatedBrokerCharges();
                reservation.miscCharges += link.getAllocatedMiscCharges();
                addBreakupReservation(reservation, link.getBuyChargeBreakup());
            }
        }

        private void reserveGiftDebit(SecurityMovementEntity debit, LocalDate saleDate, Map<String, Reservation> reserved) {
            for (SecurityMovementEntity credit : creditsByDebit.getOrDefault(debit.getId(), List.of())) {
                if (credit.isVoided() || credit.getCounterpartyLotId() == null) {
                    continue;
                }
                Reservation reservation = reserved.computeIfAbsent(credit.getCounterpartyLotId(), id -> new Reservation());
                reservation.quantity += quantityBeforeSplits(credit.getQuantity(), debit.getStockCode(), saleDate,
                        debit.getMovementDate());
                reservation.brokerCharges += credit.getCharges();
                reservation.miscCharges += credit.getMiscCharges() == null ? 0.0 : credit.getMiscCharges();
                addBreakupReservation(reservation, credit.getBuyChargeBreakup());
            }
        }

        private static void addBreakupReservation(Reservation reservation, Map<String, Double> breakup) {
            if (breakup != null) {
                breakup.forEach((code, amount) -> reservation.breakup.merge(code,
                        amount == null ? 0.0 : amount, Double::sum));
            }
        }

        private double quantityBeforeSplits(double quantity, String stockCode, LocalDate saleDate, LocalDate onDate) {
            double before = quantity;
            for (ReplayedAction performed : entries.actions()) {
                CorporateActionEntity action = performed.action();
                if (action.getType() == CorporateActionType.STOCK_SPLIT
                        && Objects.equals(stockCode, action.getStockCode())
                        && action.getExDate() != null && action.getExDate().isAfter(saleDate)
                        && !action.getExDate().isAfter(onDate)) {
                    SplitRatio ratio = SplitRatio.parse(action.getRatio());
                    before = before * ratio.oldShares() / ratio.newShares();
                }
            }
            return before;
        }

        private static void syncCopies(Map<String, AssetEntity> copies, List<MatchedLot> matched) {
            for (MatchedLot lot : matched) {
                AssetEntity original = copies.get(lot.asset().getId());
                if (original == null) {
                    continue;
                }
                original.setQuantity(original.getQuantity() - lot.quantity());
                original.setSellTransactionIds(new ArrayList<>(lot.asset().getSellTransactionIds()));
                original.setAllocatedBuyCharges(lot.asset().getAllocatedBuyCharges());
                original.setAllocatedBuyMiscCharges(lot.asset().getAllocatedBuyMiscCharges());
            }
        }

        private static Map<String, Double> reducedBreakup(Map<String, Double> breakup, Map<String, Double> taken) {
            if (breakup == null || breakup.isEmpty()) {
                return breakup;
            }
            return subtractBreakup(breakup, taken);
        }

        private static AssetEntity saleCopy(AssetEntity lot, double quantity, double brokerCharges, double miscCharges,
                                            Map<String, Double> breakup) {
            AssetEntity copy = new AssetEntity();
            copy.setId(lot.getId());
            copy.setEmail(lot.getEmail());
            copy.setStockCode(lot.getStockCode());
            copy.setStockName(lot.getStockName());
            copy.setIsin(lot.getIsin());
            copy.setExchangeName(lot.getExchangeName());
            copy.setBrokerName(lot.getBrokerName());
            copy.setPrice(lot.getPrice());
            copy.setQuantity(quantity);
            copy.setAssetType(lot.getAssetType());
            copy.setMaturityDate(lot.getMaturityDate());
            copy.setTransactionDate(lot.getTransactionDate());
            copy.setAvailableFrom(lot.getAvailableFrom());
            copy.setCostEvidence(lot.getCostEvidence());
            copy.setAcquisitionDateBound(lot.getAcquisitionDateBound());
            copy.setPreviousOwnerAcquisition(lot.getPreviousOwnerAcquisition());
            copy.setSegment(lot.getSegment());
            copy.setAccountHolderId(lot.getAccountHolderId());
            copy.setTransactionType(lot.getTransactionType());
            copy.setCorporateActionType(lot.getCorporateActionType());
            copy.setBrokerCharges(brokerCharges);
            copy.setMiscCharges(miscCharges);
            copy.setAllocatedBuyCharges(lot.getAllocatedBuyCharges());
            copy.setAllocatedBuyMiscCharges(lot.getAllocatedBuyMiscCharges());
            copy.setBuyChargeBreakup(breakup == null ? null : new LinkedHashMap<>(breakup));
            copy.setBuyTransactionIds(lot.getBuyTransactionIds() == null ? new ArrayList<>()
                    : new ArrayList<>(lot.getBuyTransactionIds()));
            copy.setSellTransactionIds(lot.getSellTransactionIds() == null ? new ArrayList<>()
                    : new ArrayList<>(lot.getSellTransactionIds()));
            copy.setCorporateActions(lot.getCorporateActions() == null ? new ArrayList<>()
                    : new ArrayList<>(lot.getCorporateActions()));
            return copy;
        }

        private static final class Reservation {
            private double quantity;
            private double brokerCharges;
            private double miscCharges;
            private final Map<String, Double> breakup = new LinkedHashMap<>();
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
