package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.trade.service.SaleShortfall;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** The earliest opening is the checkpoint for trades that precede it. */
@Service
@RequiredArgsConstructor
public class OpeningPositions {

    private final SecurityMovementRepository movements;

    public Optional<Checkpoint> first(HoldingKey key) {
        List<SecurityMovementEntity> openings = movements
                .findByEmailAndAccountHolderIdAndStockCodeAndReasonCodeAndVoidedFalse(
                        key.email(), key.accountHolderId(), key.stockCode(), MovementReasonCode.OPENING_POSITION)
                .stream().filter(row -> Objects.equals(key.brokerName(), row.getBrokerName()))
                .sorted(Comparator.comparing(SecurityMovementEntity::getMovementDate)).toList();
        return openings.isEmpty() ? Optional.empty() : Optional.of(checkpoint(openings));
    }

    void voidAtCheckpoint(Checkpoint checkpoint) {
        checkpoint.movements().forEach(row -> {
            row.setVoided(true);
            row.setVoidedAt(LocalDateTime.now(ZoneOffset.UTC));
        });
        movements.flush();
    }

    /** Saves a residual opening for the unexplained difference in the checkpoint's transaction (W-602 C3, C4). */
    SecurityMovementEntity saveResidual(SecurityMovementEntity opening, double residualQuantity, double derivedQuantity) {
        SecurityMovementEntity residual = new SecurityMovementEntity();
        residual.setEmail(opening.getEmail());
        residual.setAccountHolderId(opening.getAccountHolderId());
        residual.setBrokerName(opening.getBrokerName());
        residual.setAssetType(opening.getAssetType());
        residual.setStockCode(opening.getStockCode());
        residual.setStockName(opening.getStockName());
        residual.setIsin(opening.getIsin());
        residual.setDirection(opening.getDirection());
        residual.setReasonCode(opening.getReasonCode());
        residual.setQuantity(residualQuantity);
        residual.setMovementDate(opening.getMovementDate());
        residual.setAcquisitionDate(opening.getAcquisitionDate());
        residual.setAcquisitionDateBound(opening.getAcquisitionDateBound());
        residual.setAcquisitionMode(opening.getAcquisitionMode());
        residual.setOpeningSource(opening.getOpeningSource());
        residual.setUnitCost(opening.getUnitCost());
        residual.setTotalCost(opening.getTotalCost() == null
                ? null : TMoney.scale(opening.getTotalCost() * residualQuantity / opening.getQuantity()));
        residual.setCharges(TMoney.scale(opening.getCharges() * residualQuantity / opening.getQuantity()));
        residual.setNotes("Residual of opening " + opening.getId()
                + " after a backfill derived " + SaleShortfall.wholeOrDecimal(derivedQuantity));
        residual.setVoided(false);
        return movements.saveAndFlush(residual);
    }

    private static Checkpoint checkpoint(List<SecurityMovementEntity> openings) {
        LocalDate date = openings.getFirst().getMovementDate();
        return new Checkpoint(date, openings.stream().takeWhile(row -> date.equals(row.getMovementDate())).toList());
    }

    public record Checkpoint(LocalDate date, List<SecurityMovementEntity> movements) {

        public double quantity() {
            return movements.stream().mapToDouble(SecurityMovementEntity::getQuantity).sum();
        }

        public String description() {
            return "opening on " + date + " states " + SaleShortfall.wholeOrDecimal(quantity());
        }

        public boolean endsDay() {
            return movements.stream().anyMatch(row -> row.getOpeningSource() == OpeningSource.HOLDINGS_STATEMENT);
        }

        public boolean holdsTradeOn(LocalDate tradeDate) {
            return tradeDate.isBefore(date) || (endsDay() && tradeDate.equals(date));
        }

        public LocalDate coverageThrough() {
            return endsDay() ? date : date.minusDays(1);
        }

        public String coverageNeeded() {
            return "upload through " + coverageThrough() + " to check the opening";
        }
    }
}
