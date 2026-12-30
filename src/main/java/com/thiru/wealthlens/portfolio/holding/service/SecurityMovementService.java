package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningCostRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recording a security movement (W-540h1, W-526): a credit that is not a trade — an IPO allotment, an ESOP credit, or a
 * gift or family transfer from an external or another tracked holder — is stored with its depository reason code, its
 * credit date, its stated cost and, for a gift, the previous owner's acquisition date and counterparty holder. A tracked
 * giver's lots are reduced FIFO without a sale or P&amp;L row and paired with the receiver's credit movement. The holding
 * key is rebuilt in the same transaction.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class SecurityMovementService {

    private static final String OWN_ACCOUNT_TRANSFER_ROUTE = "POST /api/v1/me/portfolio/custody-transfers";
    private static final LocalDate LAST_ENTRY_DATE = LocalDate.of(9999, 12, 31);

    private final SecurityMovementRepository securityMovementRepository;
    private final AccountHolders accountHolders;
    private final HoldingRebuild holdingRebuild;
    private final PortfolioRepository portfolioRepository;
    private final HoldingKeyLock holdingKeyLock;
    private final StockRenameService stockRenameService;
    private final LateTradeRebuild lateTradeRebuild;
    private final DeliveryTradeCorrection deliveryTradeCorrection;
    private final UserChargeService userChargeService;
    private final TradeOutcomeService tradeOutcomeService;
    private final TradeCorporateActions tradeCorporateActions;
    private final TransactionRepository transactionRepository;
    private final CustodyTransferRepository custodyTransferRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final InstrumentService instrumentService;
    private final Clock clock;

    /** Stores one movement and rebuilds the affected holding key from its entries. */
    public SecurityMovementResponse record(UserMail userMail, SecurityMovementRequest request) {
        stockRenameService.requireCurrentCode(request.stockCode());
        instrumentService.requireType(request.stockCode(), assetTypeOf(request));
        refuseOpeningFieldsOnOtherReasons(request);
        MovementReasonCode reason = requireAcceptedReason(request.direction(), request.reasonCode());
        refusePreviousOwnerAcquisitionWhereDisallowed(request, reason);
        if (request.movementDate() != null && request.movementDate().isAfter(LocalDate.now(clock))) {
            throw EntryRefusal.of(EntryRefusalReason.DATED_IN_THE_FUTURE,
                    "A movement cannot be dated in the future: " + request.movementDate());
        }
        if (isGift(reason)) {
            return recordGift(userMail, request, reason);
        }
        requireCreditFacts(reason, request);
        String email = userMail.getEmail();
        AccountHolderEntity holder = accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId()));
        SecurityMovementEntity movement = entityOf(email, holder.getId(), request);
        HoldingKey key = HoldingKey.of(movement);
        holdingKeyLock.holdFor(key);
        List<String> warnings = List.of();
        if (reason == MovementReasonCode.OPENING_POSITION) {
            refuseEarlierEntries(key, request.movementDate());
            warnings = openingWarnings(userMail, key, request);
        } else {
            refuseRepeat(email, holder.getId(), request, request.unitCost(), request.totalCost());
        }
        securityMovementRepository.save(movement);

        List<CorporateActionEntity> applied = lateTradeRebuild.namePerformedActionsAfter(userMail, key, movement.getMovementDate());
        rebuildOrRefuse(userMail, key, movement.getMovementDate(), applied, "Movement not recorded: ");
        eventPublisher.publishEvent(new PendingTradeRelease.SharesArrived(key));
        log.info("Recorded a {} movement: {}", movement.getReasonCode(), movement.getId());
        return SecurityMovementResponse.from(movement, warnings);
    }

    private void refuseEarlierEntries(HoldingKey key, LocalDate date) {
        earlierEntryConflict(key, date, true).ifPresent(conflict -> {
            throw EntryRefusal.of(EntryRefusalReason.EARLIER_ENTRY_RECORDED, "Opening position refused: " + conflict);
        });
    }

    /** First non-voided entry for {@code key} on or before {@code date}; empty when none conflicts (W-586a C4, W-591 C3). */
    @Transactional(readOnly = true)
    Optional<String> earlierEntryConflict(HoldingKey key, LocalDate date, boolean allowSameDayOpening) {
        return firstRecordedEntry(key, date, allowSameDayOpening)
                .map(entry -> entry.kind() + " " + entry.id() + " on " + entry.date() + " is already recorded for this holding");
    }

    /** Earliest non-voided recorded entry date for {@code key} across the same sources {@link #earlierEntryConflict} checks. */
    @Transactional(readOnly = true)
    Optional<LocalDate> earliestRecordedEntryDate(HoldingKey key) {
        return firstRecordedEntry(key, LAST_ENTRY_DATE, false).map(OpeningEntry::date);
    }

    private Optional<OpeningEntry> firstRecordedEntry(HoldingKey key, LocalDate date, boolean allowSameDayOpening) {
        Stream<OpeningEntry> trades = transactionRepository.findRecordedThrough(key.email(), key.stockCode(),
                        key.brokerName(), key.accountHolderId(), date, PageRequest.of(0, 1)).stream()
                .map(row -> new OpeningEntry("trade", row.getId(), row.getTransactionDate()));
        Stream<OpeningEntry> movements = securityMovementRepository.findByEmailAndStockCode(key.email(), key.stockCode()).stream()
                .filter(row -> !row.isVoided() && HoldingKey.of(row).equals(key))
                .filter(row -> !row.getMovementDate().isAfter(date))
                .filter(row -> !allowSameDayOpening || row.getReasonCode() != MovementReasonCode.OPENING_POSITION
                        || !row.getMovementDate().equals(date))
                .map(row -> new OpeningEntry("movement", row.getId(), row.getMovementDate()));
        Stream<OpeningEntry> transfers = custodyTransferRepository.findByEmailAndVoidedFalse(key.email()).stream()
                .filter(row -> key.stockCode().equals(row.getStockCode()) && key.brokerName() == row.getToBroker()
                        && key.accountHolderId().equals(row.getAccountHolderId()))
                .filter(row -> !row.getTransferDate().isAfter(date))
                .map(row -> new OpeningEntry("custody transfer", row.getId(), row.getTransferDate()));
        return Stream.concat(Stream.concat(trades, movements), transfers)
                .min(Comparator.comparing(OpeningEntry::date).thenComparing(OpeningEntry::id));
    }

    private record OpeningEntry(String kind, String id, LocalDate date) {
    }

    private List<String> openingWarnings(UserMail userMail, HoldingKey key, SecurityMovementRequest request) {
        return tradeCorporateActions.performedActionsAfter(userMail, key.stockCode(), request.acquisitionDate(),
                        key.brokerName()).stream()
                .filter(action -> !action.getExDate().isAfter(request.movementDate()))
                .filter(action -> action.getType() == CorporateActionType.STOCK_SPLIT
                        || action.getType() == CorporateActionType.BONUS || action.getType() == CorporateActionType.DEMERGER)
                .map(action -> "Is " + wholeOrDecimal(request.quantity()) + " the holding after the "
                        + action.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ') + " of " + action.getExDate() + "?")
                .toList();
    }

    /** Voids one of the caller's non-voided movements and rebuilds its holding; a second void changes nothing (W-574). */
    public SecurityMovementResponse voidMovement(UserMail userMail, String id, Optional<String> why) {
        String email = userMail.getEmail();
        SecurityMovementEntity movement = securityMovementRepository.findById(id)
                .filter(row -> email.equals(row.getEmail()))
                .orElseThrow(() -> EntryRefusal.of(EntryRefusalReason.NOT_ON_FILE, "No security movement found with id: " + id));
        if (movement.isVoided()) {
            return named(List.of(SecurityMovementResponse.from(movement))).getFirst();
        }
        if (movement.getCounterpartyHolderId() != null) {
            return voidTrackedGift(userMail, movement, why);
        }
        HoldingKey key = new HoldingKey(email, movement.getStockCode(), movement.getBrokerName(), movement.getAccountHolderId());
        holdingKeyLock.holdFor(key);
        markVoided(movement, why);
        securityMovementRepository.save(movement);
        requireRebuilt(userMail, key, movement.getMovementDate());
        if (movement.getReasonCode() == MovementReasonCode.OPENING_POSITION) {
            eventPublisher.publishEvent(new PendingTradeRelease.OpeningVoided(key));
        }
        log.info("Voided a {} movement: {}", movement.getReasonCode(), movement.getId());
        return named(List.of(SecurityMovementResponse.from(movement))).getFirst();
    }

    /** Voids both halves of a tracked gift and rebuilds the giver's and receiver's holdings together (W-576). */
    private SecurityMovementResponse voidTrackedGift(UserMail userMail, SecurityMovementEntity movement, Optional<String> why) {
        String email = userMail.getEmail();
        SecurityMovementEntity debit;
        List<SecurityMovementEntity> credits;
        if (movement.getDirection() == MovementDirection.DEBIT) {
            debit = movement;
            credits = new ArrayList<>(giftCredits(email, debit));
        } else {
            debit = giftDebit(email, movement);
            credits = new ArrayList<>(giftCredits(email, debit));
            if (credits.stream().noneMatch(row -> movement.getId().equals(row.getId()))) {
                credits.add(movement);
            }
        }
        if (credits.isEmpty()) {
            throw EntryRefusal.of(EntryRefusalReason.GIFT_HALF_MISSING, "A gift between account holders cannot be voided without its credits");
        }
        HoldingKey giverKey = new HoldingKey(email, debit.getStockCode(), debit.getBrokerName(), debit.getAccountHolderId());
        List<HoldingKey> receiverKeys = credits.stream().map(HoldingKey::of).distinct().toList();
        lockBoth(giverKey, receiverKeys.getFirst());
        List<SecurityMovementEntity> rows = new ArrayList<>();
        rows.add(debit);
        rows.addAll(credits);
        for (SecurityMovementEntity row : rows) {
            if (!row.isVoided()) {
                markVoided(row, why);
                securityMovementRepository.save(row);
            }
        }
        requireRebuilt(userMail, giverKey, debit.getMovementDate());
        for (HoldingKey receiverKey : receiverKeys) {
            requireRebuilt(userMail, receiverKey, debit.getMovementDate());
        }
        log.info("Voided a {} gift: movement {}", debit.getReasonCode(), debit.getId());
        return named(List.of(SecurityMovementResponse.from(movement))).getFirst();
    }

    private static void markVoided(SecurityMovementEntity movement, Optional<String> why) {
        movement.setVoided(true);
        movement.setVoidedAt(LocalDateTime.now(ZoneOffset.UTC));
        movement.setVoidReason(why.orElse(null));
    }

    private List<SecurityMovementEntity> giftCredits(String email, SecurityMovementEntity debit) {
        List<SecurityMovementEntity> all = securityMovementRepository.findByEmail(email);
        List<SecurityMovementEntity> linked = all.stream()
                .filter(row -> row.getDirection() == MovementDirection.CREDIT)
                .filter(row -> debit.getId().equals(row.getCounterpartyMovementId())).toList();
        if (!linked.isEmpty()) {
            return linked;
        }
        return all.stream()
                .filter(row -> row.getDirection() == MovementDirection.CREDIT)
                .filter(row -> row.getCounterpartyMovementId() == null)
                .filter(row -> sameGift(debit, row))
                .toList();
    }

    private SecurityMovementEntity giftDebit(String email, SecurityMovementEntity credit) {
        if (credit.getCounterpartyMovementId() != null) {
            return securityMovementRepository.findById(credit.getCounterpartyMovementId())
                    .filter(row -> email.equals(row.getEmail()) && row.getDirection() == MovementDirection.DEBIT)
                    .orElseThrow(() -> EntryRefusal.of(EntryRefusalReason.GIFT_HALF_MISSING, "No security movement found with id: " + credit.getCounterpartyMovementId()));
        }
        return securityMovementRepository.findByEmail(email).stream()
                .filter(row -> row.getDirection() == MovementDirection.DEBIT)
                .filter(row -> sameGift(row, credit))
                .findFirst().orElseThrow(() -> EntryRefusal.of(EntryRefusalReason.GIFT_HALF_MISSING, "A gift between account holders cannot be voided without its debit"));
    }

    private static boolean sameGift(SecurityMovementEntity debit, SecurityMovementEntity credit) {
        return Objects.equals(debit.getStockCode(), credit.getStockCode())
                && debit.getBrokerName() == credit.getBrokerName()
                && Objects.equals(debit.getMovementDate(), credit.getMovementDate())
                && debit.getReasonCode() == credit.getReasonCode()
                && Objects.equals(debit.getAccountHolderId(), credit.getCounterpartyHolderId())
                && Objects.equals(debit.getCounterpartyHolderId(), credit.getAccountHolderId());
    }

    private void requireRebuilt(UserMail userMail, HoldingKey key, LocalDate movementDate) {
        rebuildOrRefuse(userMail, key, movementDate, List.of(), "Movement not voided: ");
    }

    /**
     * States what an opening position's shares cost, where it was recorded without a cost or with a wrong one, and works the holding
     * and its sales out again (W-720). Voiding and entering it again cannot do this once some of the shares are sold.
     */
    public SecurityMovementResponse stateOpeningCost(UserMail userMail, String id, OpeningCostRequest cost) {
        String email = userMail.getEmail();
        SecurityMovementEntity opening = securityMovementRepository.findById(id)
                .filter(row -> email.equals(row.getEmail()))
                .orElseThrow(() -> EntryRefusal.of(EntryRefusalReason.NOT_ON_FILE, "No security movement found with id: " + id));
        if (opening.isVoided() || opening.getReasonCode() != MovementReasonCode.OPENING_POSITION) {
            throw EntryRefusal.of(EntryRefusalReason.NOT_AN_OPENING, "Only an opening position that is not voided takes a cost afterwards");
        }
        if ((cost.unitCost() == null) == (cost.totalCost() == null)) {
            throw EntryRefusal.of(EntryRefusalReason.UNIT_OR_TOTAL_COST, "Send unitCost or totalCost, one of them");
        }
        boolean allowZero = opening.getAcquisitionMode() == AcquisitionMode.CORPORATE_ACTION;
        if (invalidCost(cost.unitCost(), allowZero) || invalidCost(cost.totalCost(), allowZero)) {
            throw EntryRefusal.of(EntryRefusalReason.COST_NOT_ABOVE_NIL, "An opening position's cost must be above zero");
        }
        HoldingKey key = HoldingKey.of(opening);
        holdingKeyLock.holdFor(key);
        opening.setUnitCost(cost.unitCost());
        opening.setTotalCost(cost.totalCost());
        securityMovementRepository.save(opening);
        rebuildOrRefuse(userMail, key, opening.getMovementDate(), List.of(), "Cost not recorded: ");
        log.info("Recorded the cost of an opening position: movement {}", opening.getId());
        return named(List.of(SecurityMovementResponse.from(opening))).getFirst();
    }

    /** The caller's movements, newest credit first, narrowed by any filter given. */
    @Transactional(readOnly = true)
    public List<SecurityMovementResponse> list(UserMail userMail, String accountHolderId, BrokerName brokerName,
                                               String stockCode, MovementReasonCode reasonCode) {
        return named(securityMovementRepository.findByEmail(userMail.getEmail()).stream()
                .filter(movement -> !present(accountHolderId) || accountHolderId.equals(movement.getAccountHolderId()))
                .filter(movement -> brokerName == null || brokerName == movement.getBrokerName())
                .filter(movement -> !present(stockCode) || stockCode.equals(movement.getStockCode()))
                .filter(movement -> reasonCode == null || reasonCode == movement.getReasonCode())
                .sorted(Comparator.comparing(SecurityMovementEntity::getMovementDate)
                        .thenComparing(SecurityMovementEntity::getId).reversed())
                .map(SecurityMovementResponse::from)
                .toList());
    }

    /** The answers with the names of their people, all read together (W-929). */
    @Transactional(readOnly = true)
    public List<SecurityMovementResponse> named(List<SecurityMovementResponse> movements) {
        Map<String, String> holders = accountHolders.names(movements.stream()
                .flatMap(movement -> Stream.of(movement.accountHolderId(), movement.counterpartyHolderId())).filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        return movements.stream().map(movement -> movement.named(holders)).toList();
    }

    /** Whether a filter names something; a blank one is not given. */
    private static boolean present(String filter) {
        return filter != null && !filter.isBlank();
    }

    /** Erases the user's movements, with the rest of their records (W-502a's holder register too). */
    public void deleteByEmail(String email) {
        securityMovementRepository.deleteByEmail(email);
    }

    private SecurityMovementResponse recordGift(UserMail userMail, SecurityMovementRequest request,
                                                MovementReasonCode reason) {
        String email = userMail.getEmail();
        if (request.direction() == MovementDirection.CREDIT && !present(request.counterpartyHolderId())) {
            return recordExternalGift(userMail, request, reason);
        }
        AccountHolderEntity giver;
        AccountHolderEntity receiver;
        if (request.direction() == MovementDirection.CREDIT) {
            receiver = accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId()));
            giver = accountHolders.resolve(email, Optional.of(request.counterpartyHolderId()));
        } else {
            if (!present(request.counterpartyHolderId())) {
                throw EntryRefusal.of(EntryRefusalReason.RECEIVER_MISSING, "A DEBIT gift needs counterpartyHolderId naming the receiving holder");
            }
            giver = accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId()));
            receiver = accountHolders.resolve(email, Optional.of(request.counterpartyHolderId()));
        }
        return recordTrackedGift(userMail, request, reason, giver, receiver);
    }

    /** A gift received from outside the app, carrying the previous owner's stated cost and acquisition date. */
    private SecurityMovementResponse recordExternalGift(UserMail userMail, SecurityMovementRequest request,
                                                        MovementReasonCode reason) {
        requireCreditIdentity(request);
        requirePositiveCosts(request);
        if (request.unitCost() == null && request.totalCost() == null) {
            throw EntryRefusal.of(EntryRefusalReason.COST_MISSING, "A " + reason + " gift credit needs the previous owner's unit cost or total cost");
        }
        if (request.previousOwnerAcquisitionDate() == null) {
            throw EntryRefusal.of(EntryRefusalReason.PREVIOUS_OWNER_DATE_MISSING, "A " + reason + " gift needs the previous owner's acquisition date");
        }
        if (request.previousOwnerAcquisitionDate().isAfter(request.movementDate())) {
            throw EntryRefusal.of(EntryRefusalReason.PREVIOUS_OWNER_AFTER_RECEIPT, "The previous owner's acquisition date " + request.previousOwnerAcquisitionDate()
                    + " is after the movement date " + request.movementDate());
        }
        String email = userMail.getEmail();
        AccountHolderEntity holder = accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId()));
        SecurityMovementEntity movement = entityOf(email, holder.getId(), request);
        movement.setCounterpartyHolderId(null);
        HoldingKey key = new HoldingKey(email, movement.getStockCode(), movement.getBrokerName(), holder.getId());
        holdingKeyLock.holdFor(key);
        refuseRepeat(email, holder.getId(), request, request.unitCost(), request.totalCost());
        securityMovementRepository.save(movement);
        List<CorporateActionEntity> applied = lateTradeRebuild.namePerformedActionsAfter(userMail, key, movement.getMovementDate());
        rebuildOrRefuse(userMail, key, movement.getMovementDate(), applied, "Movement not recorded: ");
        eventPublisher.publishEvent(new PendingTradeRelease.SharesArrived(key));
        log.info("Recorded a {} movement: {}", movement.getReasonCode(), movement.getId());
        return SecurityMovementResponse.from(movement);
    }

    /** A gift from one tracked holder to another: the giver's lots leave FIFO and the receiver gets credit rows. */
    private SecurityMovementResponse recordTrackedGift(UserMail userMail, SecurityMovementRequest request,
                                                       MovementReasonCode reason, AccountHolderEntity giver,
                                                       AccountHolderEntity receiver) {
        if (giver.getId().equals(receiver.getId())) {
            throw EntryRefusal.of(EntryRefusalReason.SAME_HOLDER, "A gift to the same holder is an own-account move; use "
                    + OWN_ACCOUNT_TRANSFER_ROUTE);
        }
        requireCreditIdentity(request);
        requirePositiveCosts(request);
        if (request.brokerName() == null) {
            throw EntryRefusal.of(EntryRefusalReason.BROKER_MISSING, "A gift between account holders needs its broker");
        }
        String email = userMail.getEmail();
        HoldingKey giverKey = new HoldingKey(email, request.stockCode(), request.brokerName(), giver.getId());
        HoldingKey receiverKey = new HoldingKey(email, request.stockCode(), request.brokerName(), receiver.getId());
        lockBoth(giverKey, receiverKey);
        requireNoBlockingAction(userMail, request, giverKey, receiverKey);
        List<AssetEntity> selected = selectGiftLots(email, request, giver);
        refuseTrackedGiftRepeat(email, request, giver, receiver, selected);
        List<AssetEntity> exhausted = new ArrayList<>();
        List<SecurityMovementEntity> credits = new ArrayList<>();
        SecurityMovementEntity debit = entityOf(email, giver.getId(), request);
        debit.setId(UUID.randomUUID().toString());
        debit.setCounterpartyHolderId(receiver.getId());
        double remaining = request.quantity();
        for (AssetEntity source : selected) {
            double take = remaining >= source.getQuantity() || DoubleUtil.equal(remaining, source.getQuantity())
                    ? source.getQuantity() : remaining;
            remaining -= take;
            boolean wholeLot = take >= source.getQuantity() || DoubleUtil.equal(take, source.getQuantity());
            LotChargeAllocator.ChargeShare moved = LotChargeAllocator.shareForTake(source, take,
                    fullBreakupOf(userMail, source), takenBreakupOf(userMail, source));
            credits.add(creditFromGiver(email, request, reason, new GiftCredit(giver, receiver, source, take, moved,
                    replayIdentity(source), debit.getId())));
            source.setQuantity(wholeLot ? 0.0 : source.getQuantity() - take);
            source.setBrokerCharges(TMoney.scale(source.getBrokerCharges() - moved.brokerCharges()));
            source.setMiscCharges(TMoney.scale(source.getMiscCharges() - moved.miscCharges()));
            if (wholeLot) {
                exhausted.add(source);
            } else {
                source.setBuyChargeBreakup(moved.sourceBreakup() == null ? null
                        : new LinkedHashMap<>(moved.sourceBreakup()));
                portfolioRepository.save(source);
            }
        }
        if (!exhausted.isEmpty()) {
            portfolioRepository.deleteAllById(exhausted.stream().map(AssetEntity::getId).toList());
        }
        securityMovementRepository.save(debit);
        credits.forEach(securityMovementRepository::save);
        List<CorporateActionEntity> giverActions = lateTradeRebuild.namePerformedActionsAfter(userMail, giverKey, request.movementDate());
        List<CorporateActionEntity> receiverActions = lateTradeRebuild.namePerformedActionsAfter(userMail, receiverKey, request.movementDate());
        rebuildOrRefuse(userMail, giverKey, request.movementDate(), giverActions, "Movement not recorded: ");
        rebuildOrRefuse(userMail, receiverKey, request.movementDate(), receiverActions, "Movement not recorded: ");
        eventPublisher.publishEvent(new PendingTradeRelease.SharesArrived(receiverKey));
        log.info("Recorded a {} gift: movement {}", reason, debit.getId());
        return SecurityMovementResponse.from(request.direction() == MovementDirection.DEBIT ? debit : credits.getFirst());
    }

    private void requireNoBlockingAction(UserMail userMail, SecurityMovementRequest request, HoldingKey... keys) {
        for (HoldingKey key : keys) {
            TradeCorporateActions.requireNoBlockingAction(tradeCorporateActions.dueActions(userMail,
                    key.stockCode(), request.movementDate(), key.brokerName()), key.brokerName(), request.stockCode(),
                    request.movementDate(), "gift");
        }
    }

    private Map<String, Double> fullBreakupOf(UserMail userMail, AssetEntity source) {
        if (source.getBuyChargeBreakup() != null && !source.getBuyChargeBreakup().isEmpty()) {
            return source.getBuyChargeBreakup();
        }
        if (source.getBuyTransactionIds() == null || source.getBuyTransactionIds().isEmpty()) {
            return Map.of();
        }
        return userChargeService.findOptionalForTransaction(userMail.getEmail(), source.getBuyTransactionIds().getFirst())
                .map(UserChargeEntity::getAmountByCode).orElse(Map.of());
    }

    private Map<String, Double> takenBreakupOf(UserMail userMail, AssetEntity source) {
        if (source.getId() == null) {
            return Map.of();
        }
        return tradeOutcomeService.buyChargesTakenFrom(userMail, source.getId());
    }

    private static String replayIdentity(AssetEntity lot) {
        return lot.getBuyTransactionIds() == null || lot.getBuyTransactionIds().isEmpty()
                ? lot.getId() : lot.getBuyTransactionIds().getFirst();
    }

    private List<AssetEntity> selectGiftLots(String email, SecurityMovementRequest request, AccountHolderEntity giver) {
        AssetType assetType = assetTypeOf(request);
        List<AssetEntity> open = portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(
                        email, request.brokerName(), giver.getId()).stream()
                .filter(lot -> Objects.equals(lot.getStockCode(), request.stockCode()))
                .filter(lot -> lot.getAssetType() == assetType)
                .filter(lot -> lot.getSegment() == TradeSegment.DELIVERY)
                .filter(lot -> lot.getQuantity() != null && lot.getQuantity() > 0)
                .sorted(Comparator.comparing(AssetEntity::getTransactionDate,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AssetEntity::getId))
                .toList();
        double available = open.stream().mapToDouble(AssetEntity::getQuantity).sum();
        if (available < request.quantity() && !DoubleUtil.equal(available, request.quantity())) {
            throw EntryRefusal.of(EntryRefusalReason.NOT_ENOUGH_SHARES, "Not enough DELIVERY holdings of " + request.stockCode() + " at "
                    + request.brokerName() + " for this holder to gift: " + wholeOrDecimal(available) + " held, "
                    + wholeOrDecimal(request.quantity()) + " requested");
        }
        List<AssetEntity> selected = new ArrayList<>();
        double cumulative = 0;
        for (AssetEntity lot : open) {
            if (cumulative >= request.quantity() || DoubleUtil.equal(cumulative, request.quantity())) {
                break;
            }
            if (lot.getTransactionDate() != null && lot.getTransactionDate().isAfter(request.movementDate())) {
                throw EntryRefusal.of(EntryRefusalReason.BOUGHT_AFTER_LEAVING, "The gift date " + request.movementDate() + " is before the lot's acquisition date "
                        + lot.getTransactionDate());
            }
            selected.add(lot);
            cumulative += lot.getQuantity();
        }
        return selected;
    }

    private static SecurityMovementEntity creditFromGiver(String email, SecurityMovementRequest request,
                                                          MovementReasonCode reason, GiftCredit gift) {
        AssetEntity source = gift.source();
        SecurityMovementEntity credit = new SecurityMovementEntity();
        credit.setEmail(email);
        credit.setAccountHolderId(gift.receiver().getId());
        credit.setBrokerName(request.brokerName());
        credit.setAssetType(source.getAssetType() != null ? source.getAssetType() : assetTypeOf(request));
        credit.setStockCode(source.getStockCode());
        credit.setStockName(source.getStockName() != null ? source.getStockName() : request.stockName());
        credit.setIsin(source.getIsin() != null ? source.getIsin() : request.isin());
        credit.setDirection(MovementDirection.CREDIT);
        credit.setReasonCode(reason);
        credit.setQuantity(gift.take());
        credit.setMovementDate(request.movementDate());
        credit.setPreviousOwnerAcquisitionDate(source.getTransactionDate());
        credit.setCounterpartyHolderId(gift.giver().getId());
        credit.setCounterpartyLotId(gift.sourceLotId());
        credit.setCounterpartyMovementId(gift.debitId());
        credit.setUnitCost(source.getPrice());
        credit.setTotalCost(null);
        credit.setCharges(gift.moved().brokerCharges());
        credit.setMiscCharges(gift.moved().miscCharges());
        credit.setBuyChargeBreakup(gift.moved().breakup() == null ? null : new LinkedHashMap<>(gift.moved().breakup()));
        credit.setNotes(request.notes());
        credit.setVoided(false);
        return credit;
    }

    private record GiftCredit(AccountHolderEntity giver, AccountHolderEntity receiver, AssetEntity source, double take,
                              LotChargeAllocator.ChargeShare moved, String sourceLotId, String debitId) {
    }

    private void refuseTrackedGiftRepeat(String email, SecurityMovementRequest request, AccountHolderEntity giver,
                                          AccountHolderEntity receiver, List<AssetEntity> selected) {
        if (request.direction() == MovementDirection.DEBIT) {
            refuseRepeat(email, giver.getId(), request, null, null);
        } else if (selected.size() == 1) {
            refuseRepeat(email, receiver.getId(), request, selected.getFirst().getPrice(), null);
        }
    }

    private void refuseRepeat(String email, String holderId, SecurityMovementRequest request, Double unitCost, Double totalCost) {
        double charges = request.charges() == null ? 0.0 : request.charges();
        securityMovementRepository.findByEmailAndStockCode(email, request.stockCode()).stream()
                .filter(row -> !row.isVoided())
                .filter(row -> Objects.equals(row.getAccountHolderId(), holderId))
                .filter(row -> row.getBrokerName() == request.brokerName())
                .filter(row -> row.getReasonCode() == request.reasonCode())
                .filter(row -> row.getDirection() == request.direction())
                .filter(row -> Objects.equals(row.getMovementDate(), request.movementDate()))
                .filter(row -> DoubleUtil.equal(row.getQuantity(), request.quantity()))
                .filter(row -> Objects.equals(row.getUnitCost(), unitCost))
                .filter(row -> Objects.equals(row.getTotalCost(), totalCost))
                .filter(row -> DoubleUtil.equal(row.getCharges(), charges))
                .findFirst()
                .ifPresent(row -> {
                    throw EntryRefusal.of(EntryRefusalReason.ALREADY_RECORDED, "This movement is already recorded with id: " + row.getId());
                });
    }

    /** A movement can give a scheme's later sales other lots, so they are priced again before the rebuild reads their charges (W-625b). */
    private void rebuildOrRefuse(UserMail userMail, HoldingKey key, LocalDate movementDate, List<CorporateActionEntity> applied, String refused) {
        deliveryTradeCorrection.priceSchemeSalesFrom(userMail, key, movementDate);
        HoldingRebuildResult result = holdingRebuild.rebuild(userMail, key);
        if (result.status() != HoldingRebuildStatus.REBUILT && result.status() != HoldingRebuildStatus.UNCHANGED) {
            throw EntryRefusal.of(result, applied, refused + result.reason());
        }
    }

    private void lockBoth(HoldingKey first, HoldingKey second) {
        if (HoldingKey.READING_ORDER.compare(first, second) <= 0) {
            holdingKeyLock.holdFor(first);
            holdingKeyLock.holdFor(second);
        } else {
            holdingKeyLock.holdFor(second);
            holdingKeyLock.holdFor(first);
        }
    }

    private static boolean isGift(MovementReasonCode reason) {
        return reason == MovementReasonCode.GIFT || reason == MovementReasonCode.FAMILY_TRANSFER;
    }

    private static void refusePreviousOwnerAcquisitionWhereDisallowed(SecurityMovementRequest request, MovementReasonCode reason) {
        if (request.previousOwnerAcquisition() == null) {
            return;
        }
        boolean allowed = request.direction() == MovementDirection.CREDIT
                && (isGift(reason)
                        || (reason == MovementReasonCode.OPENING_POSITION && isPreviousOwnerMode(request.acquisitionMode())));
        if (!allowed) {
            throw EntryRefusal.of(EntryRefusalReason.PREVIOUS_OWNER_NOT_EXPECTED, "previousOwnerAcquisition is accepted only on a GIFT or FAMILY_TRANSFER credit,"
                    + " or an OPENING_POSITION credit with acquisitionMode GIFT, WILL, INHERITANCE or PARTITION");
        }
    }

    private static boolean isPreviousOwnerMode(AcquisitionMode mode) {
        return mode == AcquisitionMode.GIFT || mode == AcquisitionMode.WILL
                || mode == AcquisitionMode.INHERITANCE || mode == AcquisitionMode.PARTITION;
    }

    /** The reason a movement carries, refusing a reason not recorded or an outward movement that is not a gift. */
    private static MovementReasonCode requireAcceptedReason(MovementDirection direction, MovementReasonCode reason) {
        if (reason == null || !reason.isAccepted()) {
            throw EntryRefusal.of(EntryRefusalReason.REASON_NOT_TAKEN, "The reason " + reason + " is not recorded as a security movement;"
                    + " OWN_ACCOUNT_TRANSFER uses " + OWN_ACCOUNT_TRANSFER_ROUTE);
        }
        if (direction == MovementDirection.DEBIT && !isGift(reason)) {
            throw EntryRefusal.of(EntryRefusalReason.REASON_NOT_TAKEN, "An outward (DEBIT) security movement is recorded only as a GIFT or FAMILY_TRANSFER;"
                    + " move between your own brokers at " + OWN_ACCOUNT_TRANSFER_ROUTE);
        }
        return reason;
    }

    /** The facts a credit must carry: a positive quantity, its credit date, its ISIN and the cost its reason states. */
    private static void requireCreditFacts(MovementReasonCode reason, SecurityMovementRequest request) {
        requireCreditIdentity(request);
        requirePositiveCosts(request);
        requireStatedCost(reason, request);
        if (reason == MovementReasonCode.OPENING_POSITION) {
            requireOpeningFacts(request);
        }
    }

    /** A credit's quantity, credit date and, for a security, the ISIN the lot it makes needs (W-524). */
    private static void requireCreditIdentity(SecurityMovementRequest request) {
        if (request.quantity() == null || request.quantity() <= 0) {
            throw EntryRefusal.of(EntryRefusalReason.QUANTITY_NOT_ABOVE_NIL, "A movement's quantity must be above zero");
        }
        if (request.movementDate() == null) {
            throw EntryRefusal.of(EntryRefusalReason.DATE_MISSING, "A movement must carry the date the depository credited it");
        }
        AssetType assetType = assetTypeOf(request);
        if (assetType.hasIsin() && (request.isin() == null || request.isin().isBlank())) {
            throw EntryRefusal.of(EntryRefusalReason.ISIN_MISSING, "A " + assetType + " movement needs its ISIN, as the lot it makes does (W-524)");
        }
    }

    /** A stated cost is positive except for a zero-cost corporate-action opening. */
    private static void requirePositiveCosts(SecurityMovementRequest request) {
        boolean allowZero = request.reasonCode() == MovementReasonCode.OPENING_POSITION
                && request.acquisitionMode() == AcquisitionMode.CORPORATE_ACTION;
        if (invalidCost(request.unitCost(), allowZero)) {
            throw EntryRefusal.of(EntryRefusalReason.COST_NOT_ABOVE_NIL, "A movement's unit cost must be above zero");
        }
        if (invalidCost(request.totalCost(), allowZero)) {
            throw EntryRefusal.of(EntryRefusalReason.COST_NOT_ABOVE_NIL, "A movement's total cost must be above zero");
        }
        if (request.charges() != null && request.charges() < 0) {
            throw EntryRefusal.of(EntryRefusalReason.CHARGES_BELOW_NIL, "A movement's charges cannot be negative");
        }
    }

    private static boolean invalidCost(Double cost, boolean allowZero) {
        return cost != null && (!Double.isFinite(cost) || cost < 0 || (cost == 0 && !allowZero));
    }

    private static void refuseOpeningFieldsOnOtherReasons(SecurityMovementRequest request) {
        if (request.reasonCode() == MovementReasonCode.OPENING_POSITION) {
            return;
        }
        List<String> fields = new ArrayList<>();
        if (request.acquisitionDate() != null) {
            fields.add("acquisitionDate");
        }
        if (request.acquisitionDateBound() != null) {
            fields.add("acquisitionDateBound");
        }
        if (request.acquisitionMode() != null) {
            fields.add("acquisitionMode");
        }
        if (request.openingSource() != null) {
            fields.add("openingSource");
        }
        if (request.costUnknown() != null) {
            fields.add("costUnknown");
        }
        if (!fields.isEmpty()) {
            throw EntryRefusal.of(EntryRefusalReason.OPENING_FACTS_NOT_EXPECTED, "Only OPENING_POSITION accepts " + String.join(", ", fields));
        }
    }

    private static void requireOpeningFacts(SecurityMovementRequest request) {
        boolean costUnknown = Boolean.TRUE.equals(request.costUnknown());
        if (costUnknown && (request.unitCost() != null || request.totalCost() != null)) {
            throw EntryRefusal.of(EntryRefusalReason.COST_NOT_EXPECTED, "An opening position with costUnknown cannot also state a unit cost or total cost");
        }
        if (!costUnknown && request.unitCost() == null && request.totalCost() == null) {
            throw EntryRefusal.of(EntryRefusalReason.COST_MISSING, "An opening position needs its unit cost or its total cost");
        }
        if (request.acquisitionDate() == null || request.acquisitionDateBound() == null || request.acquisitionMode() == null) {
            throw EntryRefusal.of(EntryRefusalReason.OPENING_FACTS_MISSING, "An opening position needs acquisitionDate, acquisitionDateBound and acquisitionMode");
        }
        if (request.acquisitionDate().isAfter(request.movementDate())) {
            throw EntryRefusal.of(EntryRefusalReason.ACQUIRED_AFTER_OPENING, "The acquisition date " + request.acquisitionDate()
                    + " is after the opening position date " + request.movementDate());
        }
        if (present(request.counterpartyHolderId())) {
            throw EntryRefusal.of(EntryRefusalReason.OTHER_HOLDER_NOT_EXPECTED, "An opening position states the receiving holding without a counterpartyHolderId");
        }
    }

    /** The cost each credit reason states: an IPO its unit or total cost, an ESOP the fair market value on exercise. */
    private static void requireStatedCost(MovementReasonCode reason, SecurityMovementRequest request) {
        if (reason == MovementReasonCode.IPO_CREDIT && request.unitCost() == null && request.totalCost() == null) {
            throw EntryRefusal.of(EntryRefusalReason.COST_MISSING, "An IPO credit needs its unit cost or its total cost");
        }
        if (reason == MovementReasonCode.ESOP_CREDIT && request.unitCost() == null) {
            throw EntryRefusal.of(EntryRefusalReason.COST_MISSING, "An ESOP credit needs the fair market value on exercise as its unit cost");
        }
        if (reason == MovementReasonCode.ESOP_CREDIT && request.allotmentOrTransferDate() == null) {
            throw EntryRefusal.of(EntryRefusalReason.ALLOTMENT_DATE_MISSING, "An ESOP credit needs its allotment or transfer date");
        }
        if (reason == MovementReasonCode.ESOP_CREDIT
                && request.allotmentOrTransferDate().isAfter(request.movementDate())) {
            throw EntryRefusal.of(EntryRefusalReason.ALLOTTED_AFTER_CREDIT, "The ESOP allotment or transfer date " + request.allotmentOrTransferDate()
                    + " is after the credit date " + request.movementDate());
        }
    }

    private static SecurityMovementEntity entityOf(String email, String holderId, SecurityMovementRequest request) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setEmail(email);
        movement.setAccountHolderId(holderId);
        movement.setBrokerName(request.brokerName());
        movement.setAssetType(assetTypeOf(request));
        movement.setStockCode(request.stockCode());
        movement.setStockName(request.stockName());
        movement.setIsin(request.isin());
        movement.setDirection(request.direction());
        movement.setReasonCode(request.reasonCode());
        movement.setQuantity(request.quantity());
        movement.setMovementDate(request.movementDate());
        if (request.reasonCode() == MovementReasonCode.OPENING_POSITION) {
            movement.setAcquisitionDate(request.acquisitionDate());
            movement.setAcquisitionDateBound(request.acquisitionDateBound());
            movement.setAcquisitionMode(request.acquisitionMode());
            movement.setOpeningSource(Objects.requireNonNullElse(request.openingSource(), OpeningSource.HAND));
        } else {
            movement.setAllotmentOrTransferDate(request.allotmentOrTransferDate());
            movement.setPreviousOwnerAcquisitionDate(request.previousOwnerAcquisitionDate());
            movement.setCounterpartyHolderId(request.counterpartyHolderId());
        }
        movement.setPreviousOwnerAcquisition(request.previousOwnerAcquisition());
        movement.setUnitCost(request.unitCost());
        movement.setTotalCost(request.totalCost());
        movement.setCharges(request.charges() == null ? 0.0 : request.charges());
        movement.setNotes(request.notes());
        movement.setVoided(false);
        return movement;
    }

    /** The movement's asset type, equity when the caller names none — an IPO or ESOP credit is shares. */
    private static AssetType assetTypeOf(SecurityMovementRequest request) {
        return request.assetType() == null ? AssetType.EQUITY : request.assetType();
    }

    private static String wholeOrDecimal(double quantity) {
        return quantity == Math.rint(quantity) ? String.valueOf((long) quantity) : String.valueOf(quantity);
    }
}
