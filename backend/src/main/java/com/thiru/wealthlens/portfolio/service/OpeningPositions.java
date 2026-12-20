package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import java.time.LocalDate;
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
        checkpoint.movements().forEach(row -> row.setVoided(true));
        movements.flush();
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
