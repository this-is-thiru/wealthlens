package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferRequest;
import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferResponse;
import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.service.DeliveryTradeCorrection;
import com.thiru.wealthlens.portfolio.trade.service.LotChargeAllocator;
import com.thiru.wealthlens.portfolio.trade.service.PendingTradeRelease;
import com.thiru.wealthlens.portfolio.trade.service.TradeCorporateActions;
import com.thiru.wealthlens.portfolio.trade.service.TradeOutcomeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recording an own-account inter-broker custody transfer (W-525a, D-1298 D4a/D5a): reduces the source broker's lots FIFO
 * or as named, opens linked destination lots preserving acquisition date, cost, pro-rata charges, acquisition mode and
 * applied corporate-action copies, and undoes the move while no corporate action followed it.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class CustodyTransferService {

    private static final Set<AssetType> SECURITY_TYPES = Set.of(AssetType.EQUITY, AssetType.MUTUAL_FUND,
            AssetType.BOND, AssetType.GOLD_BOND);
    private static final Set<CorporateActionType> UNIT_CHANGING_ACTIONS = Set.of(CorporateActionType.STOCK_SPLIT,
            CorporateActionType.BONUS, CorporateActionType.DEMERGER, CorporateActionType.MERGER,
            CorporateActionType.CONSOLIDATION_WITH_CASH, CorporateActionType.SCHEME_MERGER,
            CorporateActionType.SEGREGATED_PORTFOLIO, CorporateActionType.RIGHTS_ENTITLEMENT,
            CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE, CorporateActionType.PARTLY_PAID_CALL);

    private final CustodyTransferRepository custodyTransferRepository;
    private final CustodyTransferLotRepository custodyTransferLotRepository;
    private final PortfolioRepository portfolioRepository;
    private final SecurityMovementRepository securityMovementRepository;
    private final AccountHolders accountHolders;
    private final HoldingKeyLock holdingKeyLock;
    private final TradeCorporateActions tradeCorporateActions;
    private final UserChargeService userChargeService;
    private final TradeOutcomeService tradeOutcomeService;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final DeliveryTradeCorrection deliveryTradeCorrection;
    private final HoldingRebuild holdingRebuild;
    private final InstrumentService instrumentService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /** Records a transfer from one broker of the holder to another and moves the chosen lots atomically. */
    public CustodyTransferResponse record(UserMail userMail, CustodyTransferRequest request) {
        requireValidRequest(request);
        if (request.transferDate().isAfter(LocalDate.now(clock))) {
            throw EntryRefusal.of(EntryRefusalReason.DATED_IN_THE_FUTURE,
                    "A custody transfer cannot be dated in the future: " + request.transferDate());
        }
        instrumentService.requireType(request.stockCode(), request.assetType());
        String email = userMail.getEmail();
        AccountHolderEntity holder = accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId()));
        HoldingKey fromKey = new HoldingKey(email, request.stockCode(), request.fromBroker(), holder.getId());
        HoldingKey toKey = new HoldingKey(email, request.stockCode(), request.toBroker(), holder.getId());
        lockBoth(fromKey, toKey);
        requireNoBlockingAction(userMail, request);
        requireNotBeforePerformedUnitChangingAction(userMail, request);
        List<AssetEntity> selected = selectLots(email, request, holder);
        CustodyTransferEntity transfer = newTransfer(userMail, holder, request, selected.getFirst());
        custodyTransferRepository.save(transfer);
        double remaining = request.quantity();
        List<AssetEntity> exhausted = new ArrayList<>();
        List<CustodyTransferLotEntity> links = new ArrayList<>();
        for (AssetEntity source : selected) {
            double take = takeOf(source, remaining);
            remaining -= take;
            links.add(moveLot(transfer, source, take, userMail));
            if (hasNothingLeft(source)) {
                exhausted.add(source);
            }
        }
        if (!exhausted.isEmpty()) {
            portfolioRepository.deleteAllById(exhausted.stream().map(AssetEntity::getId).toList());
        }
        custodyTransferLotRepository.saveAll(links);
        if (hasSaleSince(toKey, request.transferDate())) {
            rebuildOrRefuse(userMail, toKey, request.transferDate(), "recorded");
        }
        eventPublisher.publishEvent(new PendingTradeRelease.SharesArrived(toKey));
        log.info("Recorded custody transfer {}", transfer.getId());
        return CustodyTransferResponse.from(transfer, links);
    }

    /** The caller's transfers, newest transfer date first, optionally narrowed by holder, stock and voided rows. */
    @Transactional(readOnly = true)
    public List<CustodyTransferResponse> list(UserMail userMail, String accountHolderId, String stockCode,
                                              boolean includeVoided) {
        List<CustodyTransferEntity> transfers = custodyTransferRepository.findByEmail(userMail.getEmail()).stream()
                .filter(transfer -> includeVoided || !transfer.isVoided())
                .filter(transfer -> !present(accountHolderId) || accountHolderId.equals(transfer.getAccountHolderId()))
                .filter(transfer -> !present(stockCode) || stockCode.equals(transfer.getStockCode()))
                .sorted(Comparator.comparing(CustodyTransferEntity::getTransferDate)
                        .thenComparing(CustodyTransferEntity::getId).reversed())
                .toList();
        // One read for the whole list: a query for each transfer grew with the list (W-935)
        Map<String, List<CustodyTransferLotEntity>> lots = custodyTransferLotRepository
                .findByTransferIdIn(transfers.stream().map(CustodyTransferEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(CustodyTransferLotEntity::getTransferId));
        return named(transfers.stream()
                .map(transfer -> CustodyTransferResponse.from(transfer, lots.getOrDefault(transfer.getId(), List.of()))).toList());
    }

    /** The answers with their holders' names, all read together (W-929). */
    @Transactional(readOnly = true)
    public List<CustodyTransferResponse> named(List<CustodyTransferResponse> transfers) {
        Map<String, String> holders = accountHolders.names(transfers.stream().map(CustodyTransferResponse::accountHolderId).collect(Collectors.toSet()));
        return transfers.stream().map(transfer -> transfer.withAccountHolderName(holders.get(transfer.accountHolderId()))).toList();
    }

    /**
     * Undoes a transfer no corporate action followed. Where a later sale took the moved units, or took others at the sender
     * because these had left, the holding is rebuilt without the transfer, and one left short refuses the undo (W-625c).
     */
    public CustodyTransferResponse voidTransfer(UserMail userMail, String id, Optional<String> why) {
        String email = userMail.getEmail();
        CustodyTransferEntity transfer = custodyTransferRepository.findById(id)
                .filter(row -> email.equals(row.getEmail()))
                .orElseThrow(() -> EntryRefusal.of(EntryRefusalReason.NOT_ON_FILE, "No custody transfer found with id: " + id));
        if (transfer.isVoided()) {
            throw EntryRefusal.of(EntryRefusalReason.ALREADY_VOIDED, "Custody transfer " + id + " is already undone");
        }
        HoldingKey fromKey = new HoldingKey(email, transfer.getStockCode(), transfer.getFromBroker(), transfer.getAccountHolderId());
        HoldingKey toKey = new HoldingKey(email, transfer.getStockCode(), transfer.getToBroker(), transfer.getAccountHolderId());
        lockBoth(fromKey, toKey);
        List<CustodyTransferLotEntity> links = custodyTransferLotRepository.findByTransferId(id);
        requireNoActionPerformedAfterTransfer(userMail, transfer);
        List<AssetEntity> destinations = links.stream().map(link -> portfolioRepository.findById(link.getDestinationLotId()))
                .flatMap(Optional::stream).toList();
        requireNotActedOn(destinations, links, id);
        boolean unsold = isUnsold(destinations, links);
        if (unsold) {
            moveBack(transfer, destinations, links);
        }
        transfer.setVoided(true);
        transfer.setVoidedAt(LocalDateTime.now(ZoneOffset.UTC));
        transfer.setVoidReason(why.orElse(null));
        custodyTransferRepository.save(transfer);
        if (!unsold || hasSaleSince(fromKey, transfer.getTransferDate())) {
            rebuildOrRefuse(userMail, fromKey, transfer.getTransferDate(), "undone");
        }
        if (!unsold) {
            rebuildOrRefuse(userMail, toKey, transfer.getTransferDate(), "undone");
        }
        log.info("Undid custody transfer {}", id);
        return named(List.of(CustodyTransferResponse.from(transfer, links))).getFirst();
    }

    /** Erases the user's custody transfers, with the rest of their records. */
    public void deleteByEmail(String email) {
        custodyTransferRepository.deleteByEmail(email);
    }

    private static void requireValidRequest(CustodyTransferRequest request) {
        if (request.fromBroker() == null || request.toBroker() == null || request.fromBroker() == request.toBroker()) {
            throw EntryRefusal.of(EntryRefusalReason.TWO_BROKERS_NEEDED, "A custody transfer needs two different brokers; from " + request.fromBroker()
                    + " to " + request.toBroker());
        }
        if (request.quantity() == null || request.quantity() <= 0) {
            throw EntryRefusal.of(EntryRefusalReason.QUANTITY_NOT_ABOVE_NIL, "A custody transfer's quantity must be above zero");
        }
        if (request.transferDate() == null) {
            throw EntryRefusal.of(EntryRefusalReason.DATE_MISSING, "A custody transfer needs its transfer date");
        }
        if (request.dpCharge() != null && request.dpCharge() < 0) {
            throw EntryRefusal.of(EntryRefusalReason.CHARGES_BELOW_NIL, "A custody transfer's DP charge cannot be negative");
        }
        if (request.stockCode() == null || request.stockCode().isBlank()) {
            throw EntryRefusal.of(EntryRefusalReason.STOCK_MISSING, "A custody transfer needs its stock code");
        }
        requireSecurityType(request.assetType());
    }

    private static void requireSecurityType(AssetType assetType) {
        if (assetType == null || !SECURITY_TYPES.contains(assetType)) {
            throw EntryRefusal.of(EntryRefusalReason.KIND_NOT_MOVED, "A custody transfer moves a security: equity, mutual fund, bond or gold bond, not "
                    + assetType);
        }
    }

    private void requireNoBlockingAction(UserMail userMail, CustodyTransferRequest request) {
        for (BrokerName broker : List.of(request.fromBroker(), request.toBroker())) {
            TradeCorporateActions.requireNoBlockingAction(tradeCorporateActions.dueActions(userMail,
                    request.stockCode(), request.transferDate(), broker), broker, request.stockCode(),
                    request.transferDate(), "custody transfer");
        }
    }

    private void requireNotBeforePerformedUnitChangingAction(UserMail userMail, CustodyTransferRequest request) {
        LocalDate after = request.transferDate().minusDays(1);
        for (BrokerName broker : List.of(request.fromBroker(), request.toBroker())) {
            Optional<CorporateActionEntity> action = tradeCorporateActions
                    .performedActionsAfter(userMail, request.stockCode(), after, broker).stream()
                    .filter(performed -> UNIT_CHANGING_ACTIONS.contains(performed.getType()))
                    .findFirst();
            if (action.isPresent()) {
                throw EntryRefusal.of(EntryRefusalReason.CORPORATE_ACTION_PERFORMED, "Custody transfer dated " + request.transferDate() + " is on or before the performed "
                        + action.get().getType() + " " + action.get().getId() + " (ex-date " + action.get().getExDate()
                        + "); record it dated after the action");
            }
        }
    }

    private void requireNoActionPerformedAfterTransfer(UserMail userMail, CustodyTransferEntity transfer) {
        for (BrokerName broker : List.of(transfer.getFromBroker(), transfer.getToBroker())) {
            Optional<CorporateActionEntity> action = tradeCorporateActions
                    .performedActionsAfter(userMail, transfer.getStockCode(), transfer.getTransferDate(), broker).stream()
                    .findFirst();
            if (action.isPresent()) {
                throw EntryRefusal.of(EntryRefusalReason.CORPORATE_ACTION_PERFORMED, "Custody transfer " + transfer.getId() + " cannot be undone: "
                        + action.get().getType() + " " + action.get().getId() + " was performed at " + broker
                        + " after the transfer");
            }
        }
    }

    private void lockBoth(HoldingKey first, HoldingKey second) {
        if (first.brokerName().name().compareTo(second.brokerName().name()) < 0) {
            holdingKeyLock.holdFor(first);
            holdingKeyLock.holdFor(second);
        } else {
            holdingKeyLock.holdFor(second);
            holdingKeyLock.holdFor(first);
        }
    }

    private List<AssetEntity> selectLots(String email, CustodyTransferRequest request, AccountHolderEntity holder) {
        List<AssetEntity> candidates = portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(
                        email, request.fromBroker(), holder.getId()).stream()
                .filter(lot -> Objects.equals(lot.getStockCode(), request.stockCode()))
                .filter(lot -> lot.getAssetType() == request.assetType())
                .filter(lot -> lot.getSegment() == TradeSegment.DELIVERY)
                .filter(lot -> lot.getQuantity() != null && lot.getQuantity() > 0)
                .toList();
        List<AssetEntity> ordered = request.sourceLotIds() == null || request.sourceLotIds().isEmpty()
                ? oldestFirst(candidates) : namedLots(request.sourceLotIds(), candidates, request);
        double available = ordered.stream().mapToDouble(AssetEntity::getQuantity).sum();
        if (available < request.quantity() && !DoubleUtil.equal(available, request.quantity())) {
            throw EntryRefusal.of(EntryRefusalReason.NOT_ENOUGH_SHARES, "Not enough DELIVERY holdings of " + request.stockCode() + " at "
                    + request.fromBroker() + " to transfer: " + wholeOrDecimal(available) + " held, "
                    + wholeOrDecimal(request.quantity()) + " requested");
        }
        List<AssetEntity> selected = pickForQuantity(ordered, request.quantity());
        for (AssetEntity lot : selected) {
            if (lot.getTransactionDate() != null && lot.getTransactionDate().isAfter(request.transferDate())) {
                throw EntryRefusal.of(EntryRefusalReason.BOUGHT_AFTER_LEAVING, "The selected lot " + lot.getId() + " was acquired on "
                        + lot.getTransactionDate() + ", after the transfer date " + request.transferDate());
            }
        }
        return selected;
    }

    private static List<AssetEntity> oldestFirst(List<AssetEntity> candidates) {
        return candidates.stream()
                .sorted(Comparator.comparing(AssetEntity::getTransactionDate,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AssetEntity::getId))
                .toList();
    }

    private static List<AssetEntity> namedLots(List<String> sourceLotIds, List<AssetEntity> candidates,
                                               CustodyTransferRequest request) {
        Map<String, AssetEntity> byId = new HashMap<>();
        candidates.forEach(lot -> byId.put(lot.getId(), lot));
        Set<String> seen = new HashSet<>();
        List<AssetEntity> ordered = new ArrayList<>();
        for (String id : sourceLotIds) {
            if (!seen.add(id)) {
                throw EntryRefusal.of(EntryRefusalReason.LOT_NAMED_TWICE, "sourceLotIds names lot " + id + " more than once");
            }
            AssetEntity lot = byId.get(id);
            if (lot == null) {
                throw EntryRefusal.of(EntryRefusalReason.LOT_NOT_HELD, "Lot " + id + " is not an open DELIVERY lot of " + request.stockCode()
                        + " at " + request.fromBroker() + " for this account holder");
            }
            ordered.add(lot);
        }
        return ordered;
    }

    private static List<AssetEntity> pickForQuantity(List<AssetEntity> ordered, double quantity) {
        List<AssetEntity> selected = new ArrayList<>();
        double cumulative = 0;
        for (AssetEntity lot : ordered) {
            if (cumulative >= quantity || DoubleUtil.equal(cumulative, quantity)) {
                break;
            }
            selected.add(lot);
            cumulative += lot.getQuantity();
        }
        return selected;
    }

    private static double takeOf(AssetEntity lot, double remaining) {
        return remaining >= lot.getQuantity() || DoubleUtil.equal(remaining, lot.getQuantity())
                ? lot.getQuantity() : remaining;
    }

    private static CustodyTransferEntity newTransfer(UserMail userMail, AccountHolderEntity holder,
                                                     CustodyTransferRequest request, AssetEntity firstLot) {
        CustodyTransferEntity transfer = new CustodyTransferEntity();
        transfer.setId(UUID.randomUUID().toString());
        transfer.setEmail(userMail.getEmail());
        transfer.setAccountHolderId(holder.getId());
        transfer.setFromBroker(request.fromBroker());
        transfer.setToBroker(request.toBroker());
        transfer.setAssetType(request.assetType());
        transfer.setStockCode(request.stockCode());
        transfer.setStockName(request.stockName() != null ? request.stockName() : firstLot.getStockName());
        transfer.setIsin(request.isin() != null ? request.isin() : firstLot.getIsin());
        transfer.setQuantity(request.quantity());
        transfer.setTransferDate(request.transferDate());
        transfer.setDpCharge(request.dpCharge() == null ? 0.0 : request.dpCharge());
        transfer.setNotes(request.notes());
        transfer.setVoided(false);
        return transfer;
    }

    private CustodyTransferLotEntity moveLot(CustodyTransferEntity transfer, AssetEntity source, double take,
                                             UserMail userMail) {
        double lotQuantity = source.getQuantity();
        boolean wholeLot = take >= lotQuantity || DoubleUtil.equal(take, lotQuantity);
        LotChargeAllocator.ChargeShare moved = LotChargeAllocator.shareForTake(source, take, fullBreakupOf(userMail.getEmail(),
                source), takenBreakupOf(userMail, source));
        AssetEntity destination = destinationLot(transfer, source, take, moved);
        destination.setId(UUID.randomUUID().toString());
        destination.setBuyTransactionIds(new ArrayList<>(List.of(destination.getId())));
        portfolioRepository.save(destination);
        source.setQuantity(wholeLot ? 0.0 : lotQuantity - take);
        source.setBrokerCharges(TMoney.scale(source.getBrokerCharges() - moved.brokerCharges()));
        source.setMiscCharges(TMoney.scale(source.getMiscCharges() - moved.miscCharges()));
        if (!wholeLot) {
            source.setBuyChargeBreakup(moved.sourceBreakup() == null ? null : new LinkedHashMap<>(moved.sourceBreakup()));
            portfolioRepository.save(source);
        }
        return linkOf(transfer, source, destination, take, moved);
    }

    private Map<String, Double> fullBreakupOf(String email, AssetEntity source) {
        if (source.getBuyChargeBreakup() != null && !source.getBuyChargeBreakup().isEmpty()) {
            return source.getBuyChargeBreakup();
        }
        if (source.getBuyTransactionIds() == null || source.getBuyTransactionIds().isEmpty()) {
            return Map.of();
        }
        return userChargeService.findOptionalForTransaction(email, source.getBuyTransactionIds().getFirst())
                .map(UserChargeEntity::getAmountByCode).orElse(Map.of());
    }

    private Map<String, Double> takenBreakupOf(UserMail userMail, AssetEntity source) {
        if (source.getId() == null) {
            return Map.of();
        }
        return tradeOutcomeService.buyChargesTakenFrom(userMail, source.getId());
    }

    private static AssetEntity destinationLot(CustodyTransferEntity transfer, AssetEntity source, double take,
                                               LotChargeAllocator.ChargeShare moved) {
        AssetEntity destination = new AssetEntity();
        destination.setEmail(transfer.getEmail());
        destination.setStockCode(source.getStockCode());
        destination.setStockName(source.getStockName() != null ? source.getStockName() : transfer.getStockName());
        destination.setIsin(source.getIsin());
        destination.setExchangeName(source.getExchangeName());
        destination.setBrokerName(transfer.getToBroker());
        destination.setPrice(source.getPrice());
        destination.setQuantity(take);
        destination.setAssetType(source.getAssetType());
        destination.setMaturityDate(source.getMaturityDate());
        destination.setTransactionDate(source.getTransactionDate());
        destination.setAvailableFrom(transfer.getTransferDate());
        destination.setSegment(TradeSegment.DELIVERY);
        destination.setBrokerCharges(moved.brokerCharges());
        destination.setMiscCharges(moved.miscCharges());
        destination.setBuyChargeBreakup(moved.breakup() == null ? null : new LinkedHashMap<>(moved.breakup()));
        destination.setAccountHolderId(transfer.getAccountHolderId());
        destination.setTransactionType(TransactionType.BUY);
        destination.setCorporateActionType(source.getCorporateActionType());
        destination.setCorporateActions(source.getCorporateActions() == null ? new ArrayList<>()
                : new ArrayList<>(source.getCorporateActions()));
        return destination;
    }

    private CustodyTransferLotEntity linkOf(CustodyTransferEntity transfer, AssetEntity source, AssetEntity destination,
                                            double take, LotChargeAllocator.ChargeShare moved) {
        CustodyTransferLotEntity link = new CustodyTransferLotEntity();
        link.setId(UUID.randomUUID().toString());
        link.setTransferId(transfer.getId());
        link.setSourceLotId(replayIdentity(source));
        link.setDestinationLotId(destination.getId());
        link.setMovedQuantity(take);
        link.setOriginalAcquisitionDate(source.getTransactionDate());
        link.setUnitCost(source.getPrice());
        link.setAllocatedBrokerCharges(moved.brokerCharges());
        link.setAllocatedMiscCharges(moved.miscCharges());
        link.setSourceAvailableFrom(source.getAvailableFrom());
        link.setSourceAllocatedBuyCharges(source.getAllocatedBuyCharges());
        link.setSourceAllocatedBuyMiscCharges(source.getAllocatedBuyMiscCharges());
        link.setBuyChargeBreakup(moved.breakup() == null ? null : new LinkedHashMap<>(moved.breakup()));
        link.setAcquisitionMode(acquisitionModeOf(source));
        link.setCorporateActions(source.getCorporateActions() == null ? new ArrayList<>()
                : new ArrayList<>(source.getCorporateActions()));
        return link;
    }

    private static String replayIdentity(AssetEntity lot) {
        return lot.getBuyTransactionIds() == null || lot.getBuyTransactionIds().isEmpty()
                ? lot.getId() : lot.getBuyTransactionIds().getFirst();
    }

    private Optional<AssetEntity> sourceLotOf(String email, CustodyTransferEntity transfer, CustodyTransferLotEntity link) {
        return portfolioRepository.findByEmail(email).stream()
                .filter(lot -> lot.getBrokerName() == transfer.getFromBroker())
                .filter(lot -> Objects.equals(transfer.getAccountHolderId(), lot.getAccountHolderId()))
                .filter(lot -> Objects.equals(transfer.getStockCode(), lot.getStockCode()))
                .filter(lot -> replayIdentity(lot).equals(link.getSourceLotId()))
                .findFirst();
    }

    private AcquisitionMode acquisitionModeOf(AssetEntity source) {
        if (source.getCorporateActionType() != null) {
            return AcquisitionMode.CORPORATE_ACTION;
        }
        if (source.getBuyTransactionIds() != null && !source.getBuyTransactionIds().isEmpty()) {
            Optional<SecurityMovementEntity> movement = securityMovementRepository
                    .findById(source.getBuyTransactionIds().getFirst());
            if (movement.isPresent() && !movement.get().isVoided()) {
                MovementReasonCode reason = movement.get().getReasonCode();
                if (reason == MovementReasonCode.IPO_CREDIT) {
                    return AcquisitionMode.IPO;
                }
                if (reason == MovementReasonCode.ESOP_CREDIT) {
                    return AcquisitionMode.ESOP;
                }
                if (reason == MovementReasonCode.GIFT || reason == MovementReasonCode.FAMILY_TRANSFER) {
                    return AcquisitionMode.GIFT;
                }
            }
        }
        return AcquisitionMode.PURCHASE;
    }

    private static boolean hasNothingLeft(AssetEntity lot) {
        return DoubleUtil.equal(0, lot.getQuantity());
    }

    private static void requireNotActedOn(List<AssetEntity> destinations, List<CustodyTransferLotEntity> links, String transferId) {
        for (AssetEntity destination : destinations) {
            if (corporateActionCount(destination) != corporateActionCount(linkTo(destination, links))) {
                throw EntryRefusal.of(EntryRefusalReason.CORPORATE_ACTION_PERFORMED, "Custody transfer " + transferId + " cannot be undone: destination lot "
                        + destination.getId() + " was acted on since the move");
            }
        }
    }

    private static boolean isUnsold(List<AssetEntity> destinations, List<CustodyTransferLotEntity> links) {
        return destinations.size() == links.size() && destinations.stream().allMatch(destination ->
                DoubleUtil.equal(destination.getQuantity(), linkTo(destination, links).getMovedQuantity())
                        && (destination.getSellTransactionIds() == null || destination.getSellTransactionIds().isEmpty()));
    }

    private static CustodyTransferLotEntity linkTo(AssetEntity destination, List<CustodyTransferLotEntity> links) {
        return links.stream().filter(link -> destination.getId().equals(link.getDestinationLotId())).findFirst().orElseThrow();
    }

    private void moveBack(CustodyTransferEntity transfer, List<AssetEntity> destinations, List<CustodyTransferLotEntity> links) {
        List<AssetEntity> restored = new ArrayList<>();
        for (AssetEntity destination : destinations) {
            CustodyTransferLotEntity link = linkTo(destination, links);
            Optional<AssetEntity> source = sourceLotOf(transfer.getEmail(), transfer, link);
            if (source.isPresent()) {
                restoreSource(source.get(), link);
                portfolioRepository.save(source.get());
            } else {
                restored.add(recreatedSource(transfer, destination, link));
            }
        }
        portfolioRepository.deleteAllById(destinations.stream().map(AssetEntity::getId).toList());
        if (!restored.isEmpty()) {
            portfolioRepository.saveAll(restored);
        }
    }

    /** A sale on the transfer's own day counts: the replay applies the transfer before that day's trades. */
    private boolean hasSaleSince(HoldingKey key, LocalDate transferDate) {
        return tradeOutcomeRepository.findByEmail(key.email()).stream()
                .anyMatch(row -> key.equals(HoldingKey.of(row)) && !row.getSellDate().isBefore(transferDate));
    }

    /** A later sale can take other lots once units arrive or return, so a scheme's sales are priced again first (W-625c). */
    private void rebuildOrRefuse(UserMail userMail, HoldingKey key, LocalDate transferDate, String outcome) {
        deliveryTradeCorrection.priceSchemeSalesFrom(userMail, key, transferDate);
        HoldingRebuildResult result = holdingRebuild.rebuild(userMail, key);
        if (result.status() != HoldingRebuildStatus.REBUILT && result.status() != HoldingRebuildStatus.UNCHANGED) {
            throw EntryRefusal.of(result, "Custody transfer not " + outcome + ": a sale of " + key.stockCode() + " at "
                    + key.brokerName() + " on or after " + transferDate + " would take other units, and the holding cannot be rebuilt ("
                    + result.reason() + ")");
        }
    }

    private static int corporateActionCount(AssetEntity asset) {
        return asset.getCorporateActions() == null ? 0 : asset.getCorporateActions().size();
    }

    private static int corporateActionCount(CustodyTransferLotEntity link) {
        return link.getCorporateActions() == null ? 0 : link.getCorporateActions().size();
    }

    private static void restoreSource(AssetEntity source, CustodyTransferLotEntity link) {
        source.setQuantity(source.getQuantity() + link.getMovedQuantity());
        source.setBrokerCharges(TMoney.add(source.getBrokerCharges(), link.getAllocatedBrokerCharges()));
        source.setMiscCharges(TMoney.add(source.getMiscCharges(), link.getAllocatedMiscCharges()));
        source.setBuyChargeBreakup(mergedBreakup(source.getBuyChargeBreakup(), link.getBuyChargeBreakup()));
    }

    private static Map<String, Double> mergedBreakup(Map<String, Double> existing, Map<String, Double> moved) {
        if (moved == null || moved.isEmpty()) {
            return existing;
        }
        Map<String, Double> merged = existing == null ? new LinkedHashMap<>() : new LinkedHashMap<>(existing);
        moved.forEach((code, amount) -> merged.merge(code, amount == null ? 0.0 : amount, TMoney::add));
        return merged;
    }

    private static AssetEntity recreatedSource(CustodyTransferEntity transfer, AssetEntity destination,
                                               CustodyTransferLotEntity link) {
        AssetEntity source = new AssetEntity();
        source.setId(link.getSourceLotId());
        source.setEmail(transfer.getEmail());
        source.setStockCode(transfer.getStockCode());
        source.setStockName(destination.getStockName() != null ? destination.getStockName() : transfer.getStockName());
        source.setIsin(destination.getIsin() != null ? destination.getIsin() : transfer.getIsin());
        source.setExchangeName(destination.getExchangeName());
        source.setBrokerName(transfer.getFromBroker());
        source.setPrice(link.getUnitCost());
        source.setQuantity(link.getMovedQuantity());
        source.setAssetType(destination.getAssetType() != null ? destination.getAssetType() : transfer.getAssetType());
        source.setMaturityDate(destination.getMaturityDate());
        source.setTransactionDate(link.getOriginalAcquisitionDate());
        source.setAvailableFrom(link.getSourceAvailableFrom());
        source.setSegment(TradeSegment.DELIVERY);
        double allocatedBroker = link.getSourceAllocatedBuyCharges() == null ? 0.0 : link.getSourceAllocatedBuyCharges();
        double allocatedMisc = link.getSourceAllocatedBuyMiscCharges() == null ? 0.0 : link.getSourceAllocatedBuyMiscCharges();
        source.setBrokerCharges(TMoney.add(link.getAllocatedBrokerCharges(), allocatedBroker));
        source.setMiscCharges(TMoney.add(link.getAllocatedMiscCharges(), allocatedMisc));
        source.setAllocatedBuyCharges(allocatedBroker);
        source.setAllocatedBuyMiscCharges(allocatedMisc);
        source.setBuyChargeBreakup(link.getBuyChargeBreakup() == null ? null : new LinkedHashMap<>(link.getBuyChargeBreakup()));
        source.setAccountHolderId(transfer.getAccountHolderId());
        source.setTransactionType(TransactionType.BUY);
        source.setCorporateActionType(destination.getCorporateActionType());
        source.setBuyTransactionIds(new ArrayList<>(List.of(link.getSourceLotId())));
        source.setCorporateActions(link.getCorporateActions() == null ? new ArrayList<>()
                : new ArrayList<>(link.getCorporateActions()));
        return source;
    }

    private static boolean present(String filter) {
        return filter != null && !filter.isBlank();
    }

    private static String wholeOrDecimal(double quantity) {
        return quantity == Math.rint(quantity) ? String.valueOf((long) quantity) : String.valueOf(quantity);
    }
}
