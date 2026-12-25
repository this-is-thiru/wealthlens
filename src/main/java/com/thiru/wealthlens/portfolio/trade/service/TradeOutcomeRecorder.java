package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * Writes the itemised capital-gains rows for a sell — one per matched buy lot — so a sale has an itemised record to
 * file from, not only the profit-and-loss totals.
 *
 * @param asset the lot being consumed, and {@code quantity} the part of it this sell takes
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class TradeOutcomeRecorder {

    private final TradeOutcomeService tradeOutcomeService;
    private final UserChargeService userChargeService;

    private final TransactionRepository transactionRepository;
    private final SecurityMovementRepository securityMovementRepository;

    /** One consumed lot: the asset it came from and how much of it this sell took. */
    public record MatchedLot(AssetEntity asset, double quantity, double originalQuantity) {
    }

    /**
     * The lots as the charge engine reads them. What earlier sales took is looked up for a fund's lots only: a scheme's free units are
     * the one charge fact that rests on it (W-303b).
     */
    public List<BuyContext> lotsOf(UserMail userMail, List<MatchedLot> lots) {
        Map<String, Double> soldBefore = tradeOutcomeService.unitsSoldByLot(userMail.getEmail(), lots.stream().map(MatchedLot::asset)
                .filter(lot -> lot.getAssetType() == AssetType.MUTUAL_FUND).map(AssetEntity::getId).toList());
        return lots.stream().map(lot -> {
            double sold = soldBefore.getOrDefault(lot.asset().getId(), 0.0);
            return new BuyContext(lot.quantity(), lot.asset().getTransactionDate(), lot.asset().getPrice(),
                    Optional.ofNullable(lot.asset().getAssetType()), lot.originalQuantity() + sold, sold);
        }).toList();
    }

    /**
     * Saves one row per lot and returns them, in lot order: the sale's charges and net profit are computed once, by
     * {@link SaleApportionment}, and the P&amp;L folds these rows rather than computing them again (W-169).
     */
    public List<TradeOutcomeContext> record(UserMail userMail, AssetRequest sell, String sellTransactionId,
                                            List<MatchedLot> lots, Optional<ChargeComputation> sellComputation) {
        List<TradeOutcomeContext> rows = SaleApportionment.rows(userMail.getEmail(), sell, sellTransactionId, lots,
                sellComputation, lotFacts(userMail));
        if (rows.isEmpty()) {
            log.warn("A V2 sell of {} matched no quantity; no trade outcome recorded", sell.getStockCode());
            return rows;
        }
        rows.forEach(row -> {
            lots.stream().map(MatchedLot::asset).filter(lot -> Objects.equals(lot.getId(), row.getSourceBuyLotId()))
                    .findFirst().flatMap(lot -> movementOf(userMail, lot)).ifPresent(movement -> applyMovement(row, movement));
            tradeOutcomeService.saveTradeOutcome(userMail, row);
        });
        return rows;
    }

    private Optional<SecurityMovementEntity> movementOf(UserMail userMail, AssetEntity lot) {
        if (lot.getCorporateActionType() != null) {
            return Optional.empty();
        }
        return lot.getBuyTransactionIds().stream().findFirst().flatMap(securityMovementRepository::findById)
                .filter(movement -> userMail.getEmail().equals(movement.getEmail()) && !movement.isVoided());
    }

    private static void applyMovement(TradeOutcomeContext row, SecurityMovementEntity movement) {
        switch (movement.getReasonCode()) {
            case IPO_CREDIT -> row.setAcquisitionMode(AcquisitionMode.IPO);
            case OPENING_POSITION -> {
                row.setAcquisitionMode(movement.getAcquisitionMode());
                row.setAcquisitionDateBound(movement.getAcquisitionDateBound() != null
                        ? movement.getAcquisitionDateBound() : AcquisitionDateBound.EXACT);
                CostEvidence evidence = movement.getUnitCost() == null && movement.getTotalCost() == null
                        ? CostEvidence.UNKNOWN_COST : CostEvidence.STATED_OPENING;
                row.setCostEvidence(evidence);
                copyPreviousOwnerAcquisition(row, movement);
                if (evidence == CostEvidence.UNKNOWN_COST) {
                    row.setTotalBuyValue(0.0);
                    row.setNetProfit(0.0);
                    row.setProfitPercentage(0.0);
                }
            }
            case ESOP_CREDIT -> {
                if (movement.getAllotmentOrTransferDate() == null) {
                    throw new BadRequestException("ESOP movement " + movement.getId() + " needs its allotment or transfer date");
                }
                row.setAcquisitionMode(AcquisitionMode.ESOP);
                useAcquisitionDate(row, movement.getAllotmentOrTransferDate());
            }
            case GIFT, FAMILY_TRANSFER -> {
                if (movement.getPreviousOwnerAcquisitionDate() == null) {
                    throw new BadRequestException("Gift movement " + movement.getId()
                            + " needs the previous owner's acquisition date");
                }
                row.setAcquisitionMode(AcquisitionMode.GIFT);
                useAcquisitionDate(row, movement.getPreviousOwnerAcquisitionDate());
                copyPreviousOwnerAcquisition(row, movement);
            }
            default -> { }
        }
    }

    private static void copyPreviousOwnerAcquisition(TradeOutcomeContext row, SecurityMovementEntity movement) {
        if (movement.getPreviousOwnerAcquisition() != null) {
            row.setPreviousOwnerAcquisition(movement.getPreviousOwnerAcquisition());
        }
    }

    private static void useAcquisitionDate(TradeOutcomeContext row, LocalDate acquisitionDate) {
        row.setBuyDate(acquisitionDate);
        row.setHoldingPeriodDays(ChronoUnit.DAYS.between(row.getBuyDate(), row.getSellDate()));
    }

    /** A lot's past as the stores hold it: the buy's charge row, the rows of its earlier sales, its buy transaction. */
    private SaleApportionment.LotFacts lotFacts(UserMail userMail) {
        return new SaleApportionment.LotFacts() {
            @Override
            public Map<String, Double> buyBreakup(AssetEntity lot) {
                return buyBreakupFor(userMail, lot);
            }

            @Override
            public Map<String, Double> buyChargesTaken(AssetEntity lot) {
                return tradeOutcomeService.buyChargesTakenFrom(userMail, lot.getId());
            }

            @Override
            public double originalBuyPrice(AssetEntity lot) {
                return originalBuyPriceOf(userMail, lot);
            }
        };
    }

    /**
     * The buy price as it was actually transacted, before any corporate-action adjustment.
     *
     * <p>{@code AssetEntity.price} is the <em>current</em> price of the lot, which a bonus or split
     * rewrites. Recording both means a row can still show what was paid; recording only the
     * adjusted figure — which is what happened until now, both fields being assigned the same
     * value — loses that permanently once the lot is consumed.
     */
    private double originalBuyPriceOf(UserMail userMail, AssetEntity asset) {
        return asset.getBuyTransactionIds().stream()
                .findFirst()
                .flatMap(transactionRepository::findById)
                .map(TransactionEntity::getPrice)
                .or(() -> movementOf(userMail, asset).flatMap(SecurityMovementEntity::statedUnitCost))
                .orElseGet(() -> {
                    log.debug("No source buy or movement for lot {}; recording the adjusted price as"
                            + " the original", asset.getId());
                    return asset.getPrice();
                });
    }

    /**
     * Splits a parent lot's remaining buy charges and per-code breakdown into a demerged child lot, reading the lot's past from the
     * stores ({@link LotChargeAllocator#splitForDemerger}).
     */
    public void splitBuyChargesForDemerger(AssetEntity parent, AssetEntity child, double secondaryPricePercentage) {
        LotChargeAllocator.splitForDemerger(parent, child, secondaryPricePercentage, lotFacts(UserMail.from(parent.getEmail())));
    }

    /**
     * What the engine recorded against the buy, by code.
     *
     * <p>A demerged lot (or its reduced parent) carries its own apportioned breakdown on the lot (W-474); every other
     * lot reads {@code user_charges} from its first buy transaction. Empty when the buy predates the engine.
     */
    private Map<String, Double> buyBreakupFor(UserMail userMail, AssetEntity asset) {
        if (asset.getBuyChargeBreakup() != null && !asset.getBuyChargeBreakup().isEmpty()) {
            return asset.getBuyChargeBreakup();
        }
        return asset.getBuyTransactionIds().stream()
                .findFirst()
                .flatMap(id -> userChargeService.findOptionalForTransaction(userMail.getEmail(), id))
                .map(UserChargeEntity::getAmountByCode)
                .orElseGet(Map::of);
    }
}
