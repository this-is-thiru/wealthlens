package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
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

    private final SecurityMovementRepository securityMovementRepository;
    private final AccountHolders accountHolders;
    private final HoldingRebuild holdingRebuild;
    private final PortfolioRepository portfolioRepository;
    private final HoldingKeyLock holdingKeyLock;
    private final StockRenameService stockRenameService;
    private final LateTradeRebuild lateTradeRebuild;

    /** Stores one movement and rebuilds the affected holding key from its entries. */
    public SecurityMovementResponse record(UserMail userMail, SecurityMovementRequest request) {
        stockRenameService.requireCurrentCode(request.stockCode());
        MovementReasonCode reason = requireAcceptedReason(request.direction(), request.reasonCode());
        if (isGift(reason)) {
            return recordGift(userMail, request, reason);
        }
        requireCreditFacts(reason, request);
        String email = userMail.getEmail();
        AccountHolderEntity holder = accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId()));
        refuseRepeat(email, holder.getId(), request, request.unitCost(), request.totalCost());
        SecurityMovementEntity movement = entityOf(email, holder.getId(), request);
        securityMovementRepository.save(movement);

        HoldingKey key = new HoldingKey(email, movement.getStockCode(), movement.getBrokerName(), holder.getId());
        lateTradeRebuild.namePerformedActionsAfter(userMail, key, movement.getMovementDate());
        rebuildOrRefuse(userMail, key);
        log.info("Recorded a {} movement of {} at {}", movement.getReasonCode(), movement.getStockCode(), movement.getMovementDate());
        return SecurityMovementResponse.from(movement);
    }

    /** Voids one of the caller's non-voided movements and rebuilds its holding; a second void changes nothing (W-574). */
    public SecurityMovementResponse voidMovement(UserMail userMail, String id) {
        String email = userMail.getEmail();
        SecurityMovementEntity movement = securityMovementRepository.findById(id)
                .filter(row -> email.equals(row.getEmail()))
                .orElseThrow(() -> new BadRequestException("No security movement found with id: " + id));
        if (movement.getCounterpartyHolderId() != null) {
            throw new BadRequestException("A gift between account holders cannot be voided yet");
        }
        if (movement.isVoided()) {
            return SecurityMovementResponse.from(movement);
        }
        movement.setVoided(true);
        securityMovementRepository.save(movement);
        HoldingKey key = new HoldingKey(email, movement.getStockCode(), movement.getBrokerName(), movement.getAccountHolderId());
        HoldingRebuildResult result = holdingRebuild.rebuild(userMail, key);
        if (result.status() != HoldingRebuildStatus.REBUILT && result.status() != HoldingRebuildStatus.UNCHANGED) {
            throw new BadRequestException("Movement not voided: " + result.reason());
        }
        log.info("Voided a {} movement of {} at {}", movement.getReasonCode(), movement.getStockCode(), movement.getMovementDate());
        return SecurityMovementResponse.from(movement);
    }

    /** The caller's movements, newest credit first, narrowed by any filter given. */
    @Transactional(readOnly = true)
    public List<SecurityMovementResponse> list(UserMail userMail, String accountHolderId, BrokerName brokerName,
                                               String stockCode, MovementReasonCode reasonCode) {
        return securityMovementRepository.findByEmail(userMail.getEmail()).stream()
                .filter(movement -> !present(accountHolderId) || accountHolderId.equals(movement.getAccountHolderId()))
                .filter(movement -> brokerName == null || brokerName == movement.getBrokerName())
                .filter(movement -> !present(stockCode) || stockCode.equals(movement.getStockCode()))
                .filter(movement -> reasonCode == null || reasonCode == movement.getReasonCode())
                .sorted(Comparator.comparing(SecurityMovementEntity::getMovementDate)
                        .thenComparing(SecurityMovementEntity::getId).reversed())
                .map(SecurityMovementResponse::from)
                .toList();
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
                throw new BadRequestException("A DEBIT gift needs counterpartyHolderId naming the receiving holder");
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
            throw new BadRequestException("A " + reason + " gift credit needs the previous owner's unit cost or total cost");
        }
        if (request.previousOwnerAcquisitionDate() == null) {
            throw new BadRequestException("A " + reason + " gift needs the previous owner's acquisition date");
        }
        if (request.previousOwnerAcquisitionDate().isAfter(request.movementDate())) {
            throw new BadRequestException("The previous owner's acquisition date " + request.previousOwnerAcquisitionDate()
                    + " is after the movement date " + request.movementDate());
        }
        String email = userMail.getEmail();
        AccountHolderEntity holder = accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId()));
        refuseRepeat(email, holder.getId(), request, request.unitCost(), request.totalCost());
        SecurityMovementEntity movement = entityOf(email, holder.getId(), request);
        movement.setCounterpartyHolderId(null);
        securityMovementRepository.save(movement);
        HoldingKey key = new HoldingKey(email, movement.getStockCode(), movement.getBrokerName(), holder.getId());
        lateTradeRebuild.namePerformedActionsAfter(userMail, key, movement.getMovementDate());
        rebuildOrRefuse(userMail, key);
        log.info("Recorded a {} movement of {} at {}", movement.getReasonCode(), movement.getStockCode(),
                movement.getMovementDate());
        return SecurityMovementResponse.from(movement);
    }

    /** A gift from one tracked holder to another: the giver's lots leave FIFO and the receiver gets credit rows. */
    private SecurityMovementResponse recordTrackedGift(UserMail userMail, SecurityMovementRequest request,
                                                       MovementReasonCode reason, AccountHolderEntity giver,
                                                       AccountHolderEntity receiver) {
        if (giver.getId().equals(receiver.getId())) {
            throw new BadRequestException("A gift to the same holder is an own-account move; use "
                    + OWN_ACCOUNT_TRANSFER_ROUTE);
        }
        requireCreditIdentity(request);
        requirePositiveCosts(request);
        if (request.brokerName() == null) {
            throw new BadRequestException("A gift between account holders needs its broker");
        }
        String email = userMail.getEmail();
        HoldingKey giverKey = new HoldingKey(email, request.stockCode(), request.brokerName(), giver.getId());
        HoldingKey receiverKey = new HoldingKey(email, request.stockCode(), request.brokerName(), receiver.getId());
        lockBoth(giverKey, receiverKey);
        List<AssetEntity> selected = selectGiftLots(email, request, giver);
        refuseTrackedGiftRepeat(email, request, giver, receiver, selected);
        List<AssetEntity> exhausted = new ArrayList<>();
        List<SecurityMovementEntity> credits = new ArrayList<>();
        double remaining = request.quantity();
        for (AssetEntity source : selected) {
            double take = remaining >= source.getQuantity() || DoubleUtil.equal(remaining, source.getQuantity())
                    ? source.getQuantity() : remaining;
            remaining -= take;
            credits.add(creditFromGiver(email, request, reason, giver, receiver, source, take));
            source.setQuantity(source.getQuantity() - take);
            if (DoubleUtil.equal(source.getQuantity(), 0) || source.getQuantity() <= 0) {
                exhausted.add(source);
            } else {
                portfolioRepository.save(source);
            }
        }
        if (!exhausted.isEmpty()) {
            portfolioRepository.deleteAllById(exhausted.stream().map(AssetEntity::getId).toList());
        }
        SecurityMovementEntity debit = entityOf(email, giver.getId(), request);
        debit.setCounterpartyHolderId(receiver.getId());
        securityMovementRepository.save(debit);
        credits.forEach(securityMovementRepository::save);
        lateTradeRebuild.namePerformedActionsAfter(userMail, receiverKey, request.movementDate());
        rebuildOrRefuse(userMail, receiverKey);
        log.info("Recorded a {} gift of {} {} from {} to {}", reason, request.quantity(), request.stockCode(),
                giver.getId(), receiver.getId());
        return SecurityMovementResponse.from(request.direction() == MovementDirection.DEBIT ? debit : credits.getFirst());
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
            throw new BadRequestException("Not enough DELIVERY holdings of " + request.stockCode() + " at "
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
                throw new BadRequestException("The gift date " + request.movementDate() + " is before the lot's acquisition date "
                        + lot.getTransactionDate());
            }
            if (acquisitionModeOf(lot) == AcquisitionMode.ESOP) {
                throw new BadRequestException("ESOP shares cannot be gifted: the proviso to 1961 s.47(iii) excludes shares"
                        + " allotted or transferred under an employee stock option plan from the gift exemption");
            }
            selected.add(lot);
            cumulative += lot.getQuantity();
        }
        return selected;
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

    private static SecurityMovementEntity creditFromGiver(String email, SecurityMovementRequest request,
                                                          MovementReasonCode reason, AccountHolderEntity giver,
                                                          AccountHolderEntity receiver, AssetEntity source, double take) {
        SecurityMovementEntity credit = new SecurityMovementEntity();
        credit.setEmail(email);
        credit.setAccountHolderId(receiver.getId());
        credit.setBrokerName(request.brokerName());
        credit.setAssetType(source.getAssetType() != null ? source.getAssetType() : assetTypeOf(request));
        credit.setStockCode(source.getStockCode());
        credit.setStockName(source.getStockName() != null ? source.getStockName() : request.stockName());
        credit.setIsin(source.getIsin() != null ? source.getIsin() : request.isin());
        credit.setDirection(MovementDirection.CREDIT);
        credit.setReasonCode(reason);
        credit.setQuantity(take);
        credit.setMovementDate(request.movementDate());
        credit.setPreviousOwnerAcquisitionDate(source.getTransactionDate());
        credit.setCounterpartyHolderId(giver.getId());
        credit.setUnitCost(source.getPrice());
        credit.setTotalCost(null);
        credit.setCharges(0.0);
        credit.setNotes(request.notes());
        credit.setVoided(false);
        return credit;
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
                    throw new BadRequestException("This movement is already recorded with id: " + row.getId());
                });
    }

    private void rebuildOrRefuse(UserMail userMail, HoldingKey key) {
        HoldingRebuildResult result = holdingRebuild.rebuild(userMail, key);
        if (result.status() != HoldingRebuildStatus.REBUILT && result.status() != HoldingRebuildStatus.UNCHANGED) {
            throw new BadRequestException("Movement not recorded: " + result.reason());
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

    /** The reason a movement carries, refusing a reason not recorded or an outward movement that is not a gift. */
    private static MovementReasonCode requireAcceptedReason(MovementDirection direction, MovementReasonCode reason) {
        if (reason == null || !reason.isAccepted()) {
            throw new BadRequestException("The reason " + reason + " is not recorded as a security movement;"
                    + " OWN_ACCOUNT_TRANSFER uses " + OWN_ACCOUNT_TRANSFER_ROUTE);
        }
        if (direction == MovementDirection.DEBIT && !isGift(reason)) {
            throw new BadRequestException("An outward (DEBIT) security movement is recorded only as a GIFT or FAMILY_TRANSFER;"
                    + " move between your own brokers at " + OWN_ACCOUNT_TRANSFER_ROUTE);
        }
        return reason;
    }

    /** The facts a credit must carry: a positive quantity, its credit date, its ISIN and the cost its reason states. */
    private static void requireCreditFacts(MovementReasonCode reason, SecurityMovementRequest request) {
        requireCreditIdentity(request);
        requirePositiveCosts(request);
        requireStatedCost(reason, request);
    }

    /** A credit's quantity, credit date and, for a security, the ISIN the lot it makes needs (W-524). */
    private static void requireCreditIdentity(SecurityMovementRequest request) {
        if (request.quantity() == null || request.quantity() <= 0) {
            throw new BadRequestException("A movement's quantity must be above zero");
        }
        if (request.movementDate() == null) {
            throw new BadRequestException("A movement must carry the date the depository credited it");
        }
        AssetType assetType = assetTypeOf(request);
        if (assetType.hasIsin() && (request.isin() == null || request.isin().isBlank())) {
            throw new BadRequestException("A " + assetType + " movement needs its ISIN, as the lot it makes does (W-524)");
        }
    }

    /** Every cost a credit states, when it states one, is above zero. */
    private static void requirePositiveCosts(SecurityMovementRequest request) {
        if (request.unitCost() != null && request.unitCost() <= 0) {
            throw new BadRequestException("A movement's unit cost must be above zero");
        }
        if (request.totalCost() != null && request.totalCost() <= 0) {
            throw new BadRequestException("A movement's total cost must be above zero");
        }
        if (request.charges() != null && request.charges() < 0) {
            throw new BadRequestException("A movement's charges cannot be negative");
        }
    }

    /** The cost each credit reason states: an IPO its unit or total cost, an ESOP the fair market value on exercise. */
    private static void requireStatedCost(MovementReasonCode reason, SecurityMovementRequest request) {
        if (reason == MovementReasonCode.IPO_CREDIT && request.unitCost() == null && request.totalCost() == null) {
            throw new BadRequestException("An IPO credit needs its unit cost or its total cost");
        }
        if (reason == MovementReasonCode.ESOP_CREDIT && request.unitCost() == null) {
            throw new BadRequestException("An ESOP credit needs the fair market value on exercise as its unit cost");
        }
        if (reason == MovementReasonCode.ESOP_CREDIT && request.allotmentOrTransferDate() == null) {
            throw new BadRequestException("An ESOP credit needs its allotment or transfer date");
        }
        if (reason == MovementReasonCode.ESOP_CREDIT
                && request.allotmentOrTransferDate().isAfter(request.movementDate())) {
            throw new BadRequestException("The ESOP allotment or transfer date " + request.allotmentOrTransferDate()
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
        movement.setAllotmentOrTransferDate(request.allotmentOrTransferDate());
        movement.setPreviousOwnerAcquisitionDate(request.previousOwnerAcquisitionDate());
        movement.setCounterpartyHolderId(request.counterpartyHolderId());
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
