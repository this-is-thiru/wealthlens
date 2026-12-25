package com.thiru.wealthlens.brokercharges.service;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.dto.context.ChargeContext;
import com.thiru.wealthlens.brokercharges.dto.enums.AmountBasis;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.brokercharges.engine.ChargeEngine;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.service.intake.ImportFileReads;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes a charge and records what was computed.
 *
 * <p>The stored row is the source of truth. A contract note is reconstructible from one document,
 * and the profit-and-loss charge hierarchy is a projection of these rows rather than the reverse —
 * a recomputation rebuilds a period from them instead of applying deltas, because a contribution
 * already folded into a sum cannot be reliably subtracted.
 *
 * <h2>A row is written even when nothing is charged</h2>
 * Backfilling several years crosses periods with no rate card on file. A warning in a log scrolls
 * away long before anyone notices; a row carrying its reason turns up in the gaps report.
 *
 * <h2>Recomputation replaces rather than appends</h2>
 * Rows are keyed on {@code {email, transactionId}}, so re-running a quarter to correct a file
 * rewrites the same document instead of charging twice.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class UserChargeService {


    private final ChargeEngine chargeEngine;
    private final UserChargeRepository userChargeRepository;
    private final Clock clock;
    private final ImportFileReads importFileReads;

    public ChargeComputation computeAndRecord(ChargeContext context) {
        return record(context);
    }

    public List<UserChargeEntity> findHistory(String email) {
        return userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(email);
    }

    /**
     * Charge history, optionally narrowed.
     *
     * <p>The date range is answered by the database and the asset type in memory, which is
     * deliberate rather than lazy: {@code {email, transaction_date}} is indexed, so the range is the
     * predicate that does the selective work, and what survives it is one period of one user's
     * charges — small enough that a second index earns nothing.
     *
     * @param from        inclusive, or null for no range. Both bounds or neither
     * @param to          inclusive, or null for no range
     * @param assetType   null to keep every asset type
     * @throws BadRequestException if only one bound is supplied, or the range runs backwards.
     *                             A half-open range reads as "since April" to one caller and "up to
     *                             April" to another, and guessing wrong looks like missing charges
     */
    public Page<UserChargeEntity> findHistory(String email, LocalDate from, LocalDate to, AssetType assetType, Pageable pageable) {
        Optional<DatePeriod> period = DatePeriod.of(from, to);
        // The asset type is matched in the query, so a page is a full page
        Pageable newestFirst = newestFirst(pageable);
        if (period.isEmpty()) {
            return assetType == null ? userChargeRepository.findByEmail(email, newestFirst)
                    : userChargeRepository.findByEmailAndAssetType(email, assetType, newestFirst);
        }
        return assetType == null ? userChargeRepository.findByEmailAndTransactionDateBetween(email, from, to, newestFirst)
                : userChargeRepository.findByEmailAndTransactionDateBetweenAndAssetType(email, from, to, assetType, newestFirst);
    }

    /**
     * A page of {@link #findHistory(String, LocalDate, LocalDate, AssetType, Pageable)} narrowed to the rows whose stock, trade id,
     * broker or rate card contains {@code text}, every row when it is null or blank (W-660), and with {@code gapsOnly} to the rows
     * {@link #findGaps} lists (W-664).
     */
    public Page<UserChargeEntity> searchHistory(String email, LocalDate from, LocalDate to, AssetType assetType, String text,
            boolean gapsOnly, Pageable pageable) {
        Optional<String> wanted = Optional.ofNullable(text).map(String::strip).filter(typed -> !typed.isEmpty());
        if (wanted.isEmpty() && !gapsOnly) {
            return findHistory(email, from, to, assetType, pageable);
        }
        ChargeHistorySearch search = new ChargeHistorySearch(email, DatePeriod.of(from, to), Optional.ofNullable(assetType), wanted, gapsOnly);
        return userChargeRepository.findAll(search.matching(), newestFirst(pageable));
    }

    /** Newest first, the id breaking a tie (W-358c3b, D-861 C3a). */
    private static Pageable newestFirst(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "transactionDate").and(Sort.by("id")));
    }

    /** Rows whose charges could not be fully assessed. Drives the gaps report. */
    public List<UserChargeEntity> findGaps(String email) {
        return userChargeRepository.findByEmailAndResolutionInOrderByTransactionDateDescIdAsc(email, ChargeResolution.UNRESOLVED);
    }

    /**
     * The recorded charges for a transaction, or empty when there are none.
     *
     * <p>Distinct from {@link #findForTransaction} deliberately. A buy made before the engine was
     * switched on has no charge row, and ADR-32 settles that it never will — so a sell that matches
     * against such a lot must record what it can and carry on, not fail.
     */
    public Optional<UserChargeEntity> findOptionalForTransaction(String email, String transactionId) {
        return userChargeRepository.findByEmailAndTransactionId(email, transactionId);
    }

    public UserChargeEntity findForTransaction(String email, String transactionId) {
        return userChargeRepository.findByEmailAndTransactionId(email, transactionId)
                .orElseThrow(() -> new BadRequestException(
                        "No charges recorded for transaction " + transactionId));
    }

    /**
     * The recorded charges for many transactions at once, keyed by transaction id.
     *
     * <p>The batch form of {@link #findOptionalForTransaction}, for responses that carry a page of
     * trades. Ids with no charge row are simply absent from the map, which keeps "never priced"
     * distinguishable from "priced at nothing" — a distinction that outlives the rollout, because
     * ADR-32 forbids re-driving trades made before the engine was switched on.
     */
    public Map<String, UserChargeEntity> findForTransactions(String email, Collection<String> transactionIds) {
        if (transactionIds == null || transactionIds.isEmpty()) {
            return Map.of();
        }
        return userChargeRepository.findByEmailAndTransactionIdIn(email, transactionIds).stream()
                .collect(Collectors.toMap(UserChargeEntity::getTransactionId, charge -> charge,
                        (left, _) -> left));
    }

    public void deleteByEmail(String email) {
        userChargeRepository.deleteByEmail(email);
    }

    private ChargeComputation record(ChargeContext context) {
        ChargeComputation computation = chargeEngine.compute(context);

        UserChargeEntity row = importFileReads.takeNewTransaction(context.transactionId()) ? new UserChargeEntity()
                : userChargeRepository.findByEmailAndTransactionId(context.email(), context.transactionId())
                .orElseGet(UserChargeEntity::new);

        row.setEmail(context.email());
        row.setAccountHolderId(context.accountHolderId());
        row.setBrokerName(context.brokerName());
        row.setAssetType(context.assetType());
        row.setSegment(context.segment());
        row.setExchange(context.exchange());
        row.setStockCode(context.stockCode());
        row.setTransactionId(context.transactionId());
        row.setOrderId(context.orderId());
        row.setEvent(context.event());
        row.setTransactionDate(context.transactionDate());
        row.setTurnover(context.amount(AmountBasis.TURNOVER));
        row.setQuantity(context.quantity());
        write(computation, row, LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));

        userChargeRepository.save(row);
        return computation;
    }

    /** Everything a row holds of a computation; the rest of the row is the trade's. */
    static void write(ChargeComputation computation, UserChargeEntity row, LocalDateTime computedOn) {
        row.setComputedOn(computedOn);
        row.setResolution(computation.resolution());
        row.setScheduleId(computation.scheduleId());
        row.setScheduleCode(computation.scheduleCode());
        row.setStatutoryScheduleId(computation.statutoryScheduleId());
        row.setStatutoryScheduleCode(computation.statutoryScheduleCode());
        row.setInstrumentId(computation.instrumentId());
        row.setLines(new ArrayList<>(computation.lines()));
        row.setAmountByCode(computation.amountByCode());
        row.setTotalCharges(computation.total());
    }
}
