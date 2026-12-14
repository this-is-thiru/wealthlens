package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recording a security movement (W-540h1): a credit that is not a trade — an IPO allotment or an ESOP credit — is stored with
 * its depository reason code, its credit date (R-1) and the cost the credit states, then the holding key is rebuilt from its
 * entries in the same transaction, so the lot it makes appears in the holdings at once. An outward movement, a gift and an
 * own-account transfer are refused until their own items record them (W-525, W-526).
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class SecurityMovementService {

    /** What a movement that is not a credit is refused with, naming the items that will record it. */
    static final String NOT_RECORDED_YET = " is not recorded yet; the transfer and gift work records it (W-525, W-526)";

    private final SecurityMovementRepository securityMovementRepository;
    private final AccountHolders accountHolders;
    private final HoldingRebuild holdingRebuild;

    /** Stores one credit movement and rebuilds the holding key from its credit date. */
    public SecurityMovementResponse record(UserMail userMail, SecurityMovementRequest request) {
        String email = userMail.getEmail();
        MovementReasonCode reason = requireAcceptedReason(request.direction(), request.reasonCode());
        requireCreditFacts(reason, request);
        AccountHolderEntity holder = accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId()));
        SecurityMovementEntity movement = entityOf(email, holder.getId(), request);
        securityMovementRepository.save(movement);

        HoldingKey key = new HoldingKey(email, movement.getStockCode(), movement.getBrokerName(), holder.getId());
        HoldingRebuildResult result = holdingRebuild.rebuild(userMail, key);
        if (result.status() != HoldingRebuildStatus.REBUILT && result.status() != HoldingRebuildStatus.UNCHANGED) {
            throw new BadRequestException("Movement not recorded: " + result.reason());
        }
        log.info("Recorded a {} movement of {} at {}", movement.getReasonCode(), movement.getStockCode(), movement.getMovementDate());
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

    /** The reason a credit carries, refusing an outward movement and a reason whose own item has not landed. */
    private static MovementReasonCode requireAcceptedReason(MovementDirection direction, MovementReasonCode reason) {
        if (direction == MovementDirection.DEBIT) {
            throw new BadRequestException("An outward (DEBIT) security movement" + NOT_RECORDED_YET);
        }
        if (reason == null || !reason.isAccepted()) {
            throw new BadRequestException("The reason " + reason + NOT_RECORDED_YET);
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
}
