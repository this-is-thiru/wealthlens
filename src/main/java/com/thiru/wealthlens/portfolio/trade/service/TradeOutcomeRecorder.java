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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.util.function.SingletonSupplier;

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
        LotRecords lotRecords = new LotRecords(userMail.getEmail(), lots.stream().map(MatchedLot::asset).toList());
        List<TradeOutcomeContext> rows = SaleApportionment.rows(userMail.getEmail(), sell, sellTransactionId, lots,
                sellComputation, lotRecords);
        if (rows.isEmpty()) {
            log.warn("The sale {} matched no quantity; no trade outcome recorded", sellTransactionId);
            return rows;
        }
        rows.forEach(row -> {
            lots.stream().map(MatchedLot::asset).filter(lot -> Objects.equals(lot.getId(), row.getSourceBuyLotId()))
                    .findFirst().flatMap(lotRecords::movementOf).ifPresent(movement -> applyMovement(row, movement));
            tradeOutcomeService.saveTradeOutcome(userMail, row);
        });
        return rows;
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

    /**
     * Splits a parent lot's remaining buy charges and per-code breakdown into a demerged child lot, reading the lot's past from the
     * stores ({@link LotChargeAllocator#splitForDemerger}).
     */
    public void splitBuyChargesForDemerger(AssetEntity parent, AssetEntity child, double secondaryPricePercentage) {
        LotChargeAllocator.splitForDemerger(parent, child, secondaryPricePercentage, new LotRecords(parent.getEmail(), List.of(parent)));
    }

    /**
     * What the stores hold of some lots' past: each buy's charge row, the rows of earlier sales, the buy transactions and the
     * movements that brought lots in. Each kind is read once for all the lots, when first asked for: a sale over 30 lots read each
     * lot's by itself, and a demerger asks for charges only (W-961).
     */
    private final class LotRecords implements SaleApportionment.LotFacts {

        private final SingletonSupplier<Map<String, UserChargeEntity>> buyCharges;
        private final SingletonSupplier<Map<String, Map<String, Double>>> chargesTaken;
        private final SingletonSupplier<Map<String, Double>> pricesPaid;
        private final SingletonSupplier<Map<String, SecurityMovementEntity>> movements;

        private LotRecords(String email, List<AssetEntity> lots) {
            this.buyCharges = SingletonSupplier.of(() -> userChargeService.findForTransactions(email,
                    sourceIds(lots.stream().filter(lot -> !carriesItsBreakup(lot)))));
            this.chargesTaken = SingletonSupplier.of(() -> tradeOutcomeService.buyChargesTakenByLot(email,
                    lots.stream().map(AssetEntity::getId).filter(Objects::nonNull).toList()));
            this.pricesPaid = SingletonSupplier.of(() -> transactionRepository.findAllById(sourceIds(lots.stream())).stream()
                    .collect(Collectors.toMap(TransactionEntity::getId, TransactionEntity::getPrice)));
            this.movements = SingletonSupplier.of(() -> securityMovementRepository
                    .findAllById(sourceIds(lots.stream().filter(lot -> lot.getCorporateActionType() == null))).stream()
                    .filter(movement -> email.equals(movement.getEmail()) && !movement.isVoided())
                    .collect(Collectors.toMap(SecurityMovementEntity::getId, Function.identity())));
        }

        /**
         * What the engine recorded against the buy, by code.
         *
         * <p>A demerged lot (or its reduced parent) carries its own apportioned breakdown on the lot (W-474); every other
         * lot reads {@code user_charges} from its first buy transaction. Empty when the buy predates the engine.
         */
        @Override
        public Map<String, Double> buyBreakup(AssetEntity lot) {
            if (carriesItsBreakup(lot)) {
                return lot.getBuyChargeBreakup();
            }
            return sourceId(lot).map(buyCharges.obtain()::get).map(UserChargeEntity::getAmountByCode).orElseGet(Map::of);
        }

        @Override
        public Map<String, Double> buyChargesTaken(AssetEntity lot) {
            return Optional.ofNullable(lot.getId()).map(chargesTaken.obtain()::get).orElseGet(Map::of);
        }

        /**
         * The buy price as it was actually transacted, before any corporate-action adjustment.
         *
         * <p>{@code AssetEntity.price} is the <em>current</em> price of the lot, which a bonus or split
         * rewrites. Recording both means a row can still show what was paid; recording only the
         * adjusted figure — which is what happened until now, both fields being assigned the same
         * value — loses that permanently once the lot is consumed.
         */
        @Override
        public double originalBuyPrice(AssetEntity lot) {
            return sourceId(lot).map(pricesPaid.obtain()::get)
                    .or(() -> movementOf(lot).flatMap(SecurityMovementEntity::statedUnitCost))
                    .orElseGet(() -> {
                        log.debug("No source buy or movement for lot {}; recording the adjusted price as"
                                + " the original", lot.getId());
                        return lot.getPrice();
                    });
        }

        private Optional<SecurityMovementEntity> movementOf(AssetEntity lot) {
            return lot.getCorporateActionType() == null ? sourceId(lot).map(movements.obtain()::get) : Optional.empty();
        }

        private static boolean carriesItsBreakup(AssetEntity lot) {
            return lot.getBuyChargeBreakup() != null && !lot.getBuyChargeBreakup().isEmpty();
        }

        private static Optional<String> sourceId(AssetEntity lot) {
            return lot.getBuyTransactionIds().stream().findFirst();
        }

        private static List<String> sourceIds(Stream<AssetEntity> lots) {
            return lots.map(LotRecords::sourceId).flatMap(Optional::stream).distinct().toList();
        }
    }
}
