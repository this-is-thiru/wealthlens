package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.enums.NotComparedReason;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ReconciliationRowKind;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeReconciliationResponse;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * What the engine computed against what the user typed, per trade.
 *
 * <p>This is the report Phase B exists to produce. Nothing about recording the engine's figure is worth doing if
 * the deltas cannot be read and acted on, and the reason this is a service rather than a projection
 * over two collections is that most of the work is deciding which rows may legitimately be
 * subtracted from each other.
 *
 * <p>Three kinds of row are reported but excluded from the totals, because subtracting them produces
 * a number that looks like a defect and is not:
 *
 * <ul>
 *   <li><b>The computation did not resolve.</b> A trade in a period with no rate card on file
 *       computes zero for a stated reason. Counting it would read as the engine undercharging by
 *       the entire entered amount.
 *   <li><b>The transaction is gone.</b> With no entered figure there is nothing to compare, and
 *       treating the absence as zero would read as the engine overcharging by its whole total.
 *   <li><b>No charge was entered.</b> A broker's file brings none and the trade then stores nil, which reads the same way
 *       (W-872). A charge typed as 0 is stored alike, so it is read as none entered too.
 * </ul>
 *
 * <p>Sums are {@code BigDecimal}. A portfolio's worth of two-decimal figures added as doubles
 * drifts, and a totals row that disagrees with its own column by a paisa invites the reader to
 * distrust the column.
 */
@Service
@RequiredArgsConstructor
public class ChargeReconciliationService {

    private final UserChargeRepository userChargeRepository;
    private final TransactionRepository transactionRepository;
    private final InstrumentService instrumentService;

    public ChargeReconciliationResponse reconcile(String email) {
        List<UserChargeEntity> computations = userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(email);
        // No null-id filter and no merge function: findByEmail returns documents, every document
        // carries its _id, and two documents in one collection cannot share one.
        Map<String, TransactionEntity> transactionsById = transactionRepository.findByEmail(email).stream()
                .collect(Collectors.toMap(TransactionEntity::getId, Function.identity()));

        Map<String, InstrumentLabel> labels = instrumentService.labelsOf(UserChargeEntity.stockCodes(computations));

        List<ChargeReconciliationResponse.Row> rows = new ArrayList<>();
        Set<String> reconciledTransactionIds = new HashSet<>();
        BigDecimal totalComputed = BigDecimal.ZERO;
        BigDecimal totalEntered = BigDecimal.ZERO;
        int comparableCount = 0;
        int unresolvedCount = 0;
        int notEnteredCount = 0;

        for (UserChargeEntity computation : computations) {
            TransactionEntity transaction = transactionsById.get(computation.getTransactionId());
            if (transaction != null) {
                reconciledTransactionIds.add(transaction.getId());
            }

            boolean unresolved = computation.getResolution() != null && computation.getResolution().isUnresolved();
            if (unresolved) {
                unresolvedCount++;
            }

            ChargeReconciliationResponse.Row row = toRow(computation, transaction, unresolved, labels.get(computation.getStockCode()));
            rows.add(row);

            if (row.comparable()) {
                comparableCount++;
                totalComputed = totalComputed.add(BigDecimal.valueOf(row.computed()));
                totalEntered = totalEntered.add(BigDecimal.valueOf(row.entered()));
            } else if (!unresolved && transaction != null) {
                notEnteredCount++;
            }
        }

        int transactionsWithoutComputation = (int) transactionsById.keySet().stream()
                .filter(id -> !reconciledTransactionIds.contains(id))
                .count();
        return new ChargeReconciliationResponse(
                List.copyOf(rows),
                scaled(totalComputed),
                scaled(totalEntered),
                scaled(totalComputed.subtract(totalEntered)),
                comparableCount,
                unresolvedCount,
                notEnteredCount,
                transactionsWithoutComputation);
    }

    /** What the user typed as one trade's charge; empty where nothing was typed, which is stored as nil, or the trade is gone (W-770). */
    public Optional<Double> enteredCharges(String email, String transactionId) {
        return transactionRepository.findById(transactionId).filter(transaction -> transaction.getEmail().equals(email))
                .flatMap(ChargeReconciliationService::entered);
    }

    private static Optional<Double> entered(TransactionEntity transaction) {
        return Optional.of(transaction.getBrokerCharges()).filter(charge -> charge != 0);
    }

    /** A page of the report's rows, of one kind when asked. A row compares two tables, so it is made before it can be picked (W-665). */
    public Page<ChargeReconciliationResponse.Row> rows(String email, Optional<ReconciliationRowKind> only, Pageable pageable) {
        List<ChargeReconciliationResponse.Row> asked = reconcile(email).rows().stream()
                .filter(row -> only.map(kind -> kind.holds(row)).orElse(true)).toList();
        List<ChargeReconciliationResponse.Row> page = asked.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
        return new PageImpl<>(page, pageable, asked.size());
    }

    private static ChargeReconciliationResponse.Row toRow(
            UserChargeEntity computation, TransactionEntity transaction, boolean unresolved, InstrumentLabel label) {

        Double entered = Optional.ofNullable(transaction).flatMap(ChargeReconciliationService::entered).orElse(null);
        Double delta = null;
        String note = null;
        NotComparedReason notCompared = null;

        if (unresolved) {
            // The entered figure is still shown — it is the only figure this trade has — but the
            // difference is withheld, because the engine did not claim a number to differ by.
            notCompared = NotComparedReason.CHARGES_NOT_WORKED_OUT;
            note = "not compared: the computation resolved as " + computation.getResolution();
        } else if (transaction == null) {
            notCompared = NotComparedReason.TRADE_NOT_ON_FILE;
            note = "not compared: no transaction " + computation.getTransactionId() + " on file";
        } else if (entered == null) {
            notCompared = NotComparedReason.NO_CHARGE_ENTERED;
            note = "not compared: no charge was entered for this trade";
        } else {
            delta = scaled(BigDecimal.valueOf(computation.getTotalCharges())
                    .subtract(BigDecimal.valueOf(entered)));
        }

        return new ChargeReconciliationResponse.Row(
                computation.getTransactionId(),
                computation.getStockCode(),
                label == null ? null : label.name(),
                computation.getTransactionDate(),
                computation.getBrokerName(),
                computation.getAssetType(),
                computation.getEvent(),
                computation.getResolution(),
                computation.getScheduleCode(),
                computation.getTotalCharges(),
                entered,
                delta,
                delta != null,
                note,
                notCompared);
    }

    /** Delegates so there is one paise rounding in the codebase, not three (TL-8). */
    private static double scaled(BigDecimal amount) {
        return TMoney.scale(amount.doubleValue());
    }
}
