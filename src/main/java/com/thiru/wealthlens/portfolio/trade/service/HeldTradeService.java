package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.WaitingTradesRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.WaitingTradesReason;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.HeldTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.time.TLocalDateTime;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trades held for the owner's answer (W-440e1, W-440e2; D-1063 C16 C17, D-1064, D-1065), stored in
 * {@code portfolio.pending_trades} since W-540b1 (C1). The upload key matches only identical rows, so a trade entered by hand and
 * the same trade in a broker's file would both record: whichever comes second is held instead — an import row resembling a trade
 * entered by hand, or a trade entered by hand (V2, V1, the template upload) resembling an imported one — every later row of its
 * stock, broker and holder in its file waits behind it.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
@NamedInterface(name = "holdings", propagate = false)
public class HeldTradeService {

    /** The owner's margin (D-1063 C17): two prices this close are one trade written twice. */
    public static final double SAME_TRADE_PRICE_MARGIN_RUPEES = 0.05;

    /** Binary arithmetic's own error on a difference of prices, far below a paisa. */
    private static final double ROUNDING_SLACK = 1e-9;

    /** A broker import's key; any other row was entered by hand (V2, V1, the template upload). */
    public static final String IMPORT_KEY_PREFIX = "broker-trade:";

    private static final Set<PendingReasonCode> HELD_REASONS = EnumSet.of(
            PendingReasonCode.RESEMBLES_RECORDED, PendingReasonCode.WAITING_BEHIND, PendingReasonCode.REFUSED_ON_RELEASE,
            PendingReasonCode.INSIDE_TENDER_WINDOW, PendingReasonCode.OFFSETTING_PAIR, PendingReasonCode.EXCEEDS_HOLDING,
            PendingReasonCode.UNKNOWN_INSTRUMENT, PendingReasonCode.REBUILD_REFUSED);

    private static final Set<PendingReasonCode> ANSWERABLE_REASONS = EnumSet.of(
            PendingReasonCode.RESEMBLES_RECORDED, PendingReasonCode.REFUSED_ON_RELEASE,
            PendingReasonCode.INSIDE_TENDER_WINDOW, PendingReasonCode.OFFSETTING_PAIR, PendingReasonCode.EXCEEDS_HOLDING,
            PendingReasonCode.UNKNOWN_INSTRUMENT, PendingReasonCode.REBUILD_REFUSED);

    private static final Set<PendingReasonCode> WAITING_REASONS = EnumSet.of(PendingReasonCode.WAITING_BEHIND);

    private static final Set<PendingTradeStatus> KNOWN_KEY_STATUSES = EnumSet.of(
            PendingTradeStatus.PENDING, PendingTradeStatus.SAME_TRADE, PendingTradeStatus.NOT_A_TRADE);

    private static final String PENDING_TRADES_ROUTE = "GET /api/v1/me/portfolio/pending-trades";

    /** What a trade sent again by hand answers when its key's held row was already answered (W-440e2, W-585). */
    public static final String ANSWERED_BEFORE =
            "Already held for your answer, or answered as a trade already recorded (" + PENDING_TRADES_ROUTE + ")";

    private final PendingTradeRepository pendingTradeRepository;
    private final HeldTradeRepository heldTradeRepository;
    private final TransactionRepository transactionRepository;
    private final ImportFileReads importFileReads;
    private final HoldingKeyLock holdingKeyLock;

    /**
     * A trade entered by hand that the imported {@code request} may be written again: same broker, holder, stock, side, date and
     * quantity, the price within {@link #SAME_TRADE_PRICE_MARGIN_RUPEES}. A corporate action's row and an imported row never match.
     */
    @Transactional(readOnly = true)
    public Optional<TransactionEntity> resembledByHand(UserMail userMail, AssetRequest request) {
        return candidates(userMail, request).filter(trade -> !isImported(trade)).min(Comparator.comparing(TransactionEntity::getId));
    }

    /** An imported trade that {@code request}, entered by hand, may be written again: as {@link #resembledByHand}, the other way. */
    @Transactional(readOnly = true)
    public Optional<TransactionEntity> resembledImport(UserMail userMail, AssetRequest request) {
        return candidates(userMail, request).filter(HeldTradeService::isImported).min(Comparator.comparing(TransactionEntity::getId));
    }

    private Stream<TransactionEntity> candidates(UserMail userMail, AssetRequest request) {
        return tradesOn(keyOf(userMail, request), request.getTransactionDate(), request.getTransactionType(),
                () -> transactionRepository.findByEmailAndBrokerNameAndAccountHolderIdAndStockCodeAndTransactionTypeAndTransactionDate(
                        userMail.getEmail(), request.getBrokerName(), request.getAccountHolderId(), request.getStockCode(),
                        request.getTransactionType(), request.getTransactionDate()))
                .filter(trade -> trade.getCorporateActionType() == null)
                .filter(trade -> trade.getQuantity() != null && trade.getQuantity().doubleValue() == request.getQuantity())
                .filter(trade -> Math.abs(trade.getPrice() - request.getPrice()) <= SAME_TRADE_PRICE_MARGIN_RUPEES + ROUNDING_SLACK);
    }

    private Stream<TransactionEntity> tradesOn(HoldingKey key, LocalDate day, TransactionType type,
                                                Supplier<List<TransactionEntity>> read) {
        return importFileReads.tradesOn(key, day).map(trades -> trades.stream().filter(trade -> trade.getTransactionType() == type))
                .orElseGet(() -> read.get().stream());
    }

    /** Starts the intake view after the group's holding lock, freezing pending rows that could otherwise be resolved meanwhile. */
    public void readImportIntake(HoldingKey key, Set<LocalDate> dates) {
        List<PendingTradeEntity> pending = pendingTradeRepository
                .findLockedByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(
                        key.email(), key.stockCode(), key.brokerName(), key.accountHolderId(), PendingTradeStatus.PENDING);
        List<TransactionEntity> trades = transactionRepository.findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndTransactionDateIn(
                key.email(), key.stockCode(), key.brokerName(), key.accountHolderId(), dates);
        importFileReads.loadIntake(key, pending, trades);
    }

    private static HoldingKey keyOf(UserMail userMail, AssetRequest request) {
        return new HoldingKey(userMail.getEmail(), request.getStockCode(), request.getBrokerName(), request.getAccountHolderId());
    }

    public static boolean isImported(TransactionEntity trade) {
        return trade.getIdempotencyKey() != null && trade.getIdempotencyKey().startsWith(IMPORT_KEY_PREFIX);
    }

    /** What a held row resembles now, from the other source than its own: on release, a waiting row is matched in its turn. */
    @Transactional(readOnly = true)
    public Optional<TransactionEntity> resembled(UserMail userMail, PendingTradeEntity held) {
        AssetRequest request = asRequest(held);
        return held.getSource() == HeldTradeSource.BROKER_IMPORT ? resembledByHand(userMail, request)
                : resembledImport(userMail, request);
    }

    /** Whether a row with this key is already settled: recorded, or answered as a trade already recorded or not a trade. */
    @Transactional(readOnly = true)
    public boolean isSettled(UserMail userMail, String idempotencyKey) {
        return importFileReads.isSettled(idempotencyKey,
                () -> isRecorded(userMail, idempotencyKey) || isAnsweredSameTrade(userMail, idempotencyKey));
    }

    /**
     * The key a row is known by: {@code key} if it is settled, else the first of {@code earlierKeys} — the keys the same row was
     * given before W-505b (C2a) — that is, so a file recorded then is still recognised; {@code key} for a row not seen before.
     */
    @Transactional(readOnly = true)
    public String keyKnownBy(UserMail userMail, String key, List<String> earlierKeys) {
        if (isSettled(userMail, key)) {
            return key;
        }
        return earlierKeys.stream().filter(earlier -> isSettled(userMail, earlier)).findFirst().orElse(key);
    }

    /** Finds the current and historical import keys already settled before this file starts recording rows. */
    @Transactional(readOnly = true)
    public Set<String> settledAmong(UserMail userMail, Collection<String> keys) {
        List<String> candidates = List.copyOf(keys);
        Set<String> settled = new HashSet<>();
        // Keep the number of bind parameters below PostgreSQL's limit even for large files.
        int batchSize = 10_000;
        for (int start = 0; start < candidates.size(); start += batchSize) {
            List<String> batch = candidates.subList(start, Math.min(start + batchSize, candidates.size()));
            settled.addAll(transactionRepository.findIdempotencyKeys(userMail.getEmail(), batch));
            settled.addAll(pendingTradeRepository.findIdempotencyKeys(userMail.getEmail(), batch, KNOWN_KEY_STATUSES));
        }
        return settled;
    }

    @Transactional(readOnly = true)
    public boolean isRecorded(UserMail userMail, String idempotencyKey) {
        return idempotencyKey != null && transactionRepository.findByEmailAndIdempotencyKey(userMail.getEmail(), idempotencyKey).isPresent();
    }

    /** Whether this key is held, or was answered as a trade already recorded / not a trade: a row sent again is not held twice. */
    @Transactional(readOnly = true)
    public boolean isAnsweredSameTrade(UserMail userMail, String idempotencyKey) {
        return idempotencyKey != null && pendingTradeRepository.existsByEmailAndIdempotencyKeyAndStatusIn(
                userMail.getEmail(), idempotencyKey, KNOWN_KEY_STATUSES);
    }

    /** The open pending row for this idempotency key, if one is still awaiting the owner's answer (W-585 C2). */
    @Transactional(readOnly = true)
    public Optional<PendingTradeEntity> pendingForKey(UserMail userMail, String idempotencyKey) {
        if (idempotencyKey == null) {
            return Optional.empty();
        }
        return pendingTradeRepository.findByEmailAndIdempotencyKeyAndStatus(
                userMail.getEmail(), idempotencyKey, PendingTradeStatus.PENDING);
    }

    /**
     * A trade entered by hand through V2 or V1 held when it resembles an imported one (W-440e2); empty when it does not. A key
     * already recorded or known to a held row never reaches here: {@code AlreadySettled} answers it first (W-585).
     *
     * @return the answer to its caller
     */
    public Optional<String> holdIfImported(UserMail userMail, AssetRequest request, TradeFlow tradeFlow) {
        return resembledImport(userMail, request).map(imported -> {
            String id = save(userMail, request, new Origin(HeldTradeSource.BY_HAND, tradeFlow, null),
                    PendingReasonCode.RESEMBLES_RECORDED, resemblance(imported, HeldTradeSource.BY_HAND), imported.getId());
            return "Held for your answer, not recorded: " + resemblance(imported, HeldTradeSource.BY_HAND) + "; answer it at POST"
                    + " /api/v1/me/portfolio/pending-trades/" + id + "/resolution";
        });
    }

    /**
     * Where a held row came from.
     *
     * @param unitDecimals the decimals the file rounds units to, for the fund sale's rounding allowance (D-1060); null when it does
     *                     not round
     */
    public record FileRow(String fileName, int row, Integer unitDecimals) {
    }

    /**
     * Where a held trade came from and the flow it is recorded through.
     *
     * @param fileRow none for a trade entered through V2 or V1
     */
    public record Origin(HeldTradeSource source, TradeFlow tradeFlow, FileRow fileRow) {
    }

    public void holdResembling(UserMail userMail, AssetRequest request, Origin origin, TransactionEntity resembled) {
        save(userMail, request, origin, PendingReasonCode.RESEMBLES_RECORDED,
                resemblance(resembled, origin.source()), resembled.getId());
    }

    void holdExceedingSale(UserMail userMail, AssetRequest request, Origin origin, SaleShortfall shortage) {
        holdingKeyLock.holdFor(keyOf(userMail, request));
        PendingTradeEntity pending = buildPending(userMail, request, origin, PendingReasonCode.EXCEEDS_HOLDING, shortage.heldReason());
        stateShortfall(pending, Optional.of(shortage));
        persistPending(pending, origin, shortage.heldReason());
    }

    /** The shortfall's facts beside its sentence, or none once the row waits for another reason (W-737). */
    private static void stateShortfall(PendingTradeEntity row, Optional<SaleShortfall> shortage) {
        Optional<Range> missing = shortage.flatMap(SaleShortfall::gap);
        row.setHeldQuantity(shortage.map(SaleShortfall::held).orElse(null));
        row.setMissingFrom(missing.map(Range::coversFrom).orElse(null));
        row.setMissingTo(missing.map(Range::coversTo).orElse(null));
    }

    /** Holds a broker backfill row whose holding's rebuild was refused (W-586e e4 C2). */
    public void holdRebuildRefused(UserMail userMail, AssetRequest request, Origin origin, String reason) {
        save(userMail, request, origin, PendingReasonCode.REBUILD_REFUSED, reason, null);
    }

    /** Holds a broker trade row whose instrument is not yet registered in the alias registry (W-596 C1, C2). */
    public void holdUnknownInstrument(UserMail userMail, AssetRequest request, Origin origin, InstrumentAliasKind instrumentKind,
                               TradeSettlement settlement) {
        holdUnknown(userMail, request, origin, instrumentKind, pending -> pending.setSettlement(settlement));
    }

    /** Holds shares a file credits without a trade, their stock not on file (W-650d). */
    public void holdUnknownCredit(UserMail userMail, AssetRequest request, Origin origin, InstrumentAliasKind instrumentKind,
                           MovementReasonCode movementReason) {
        holdUnknown(userMail, request, origin, instrumentKind, pending -> pending.setMovementReason(movementReason));
    }

    private void holdUnknown(UserMail userMail, AssetRequest request, Origin origin, InstrumentAliasKind instrumentKind,
                             Consumer<PendingTradeEntity> fact) {
        String reason = instrumentKind + " \"" + request.getStockCode()
                + "\" is not on file; confirm its instrument at " + InstrumentAliasService.CONFIRMATION_ROUTE;
        holdingKeyLock.holdFor(keyOf(userMail, request));
        PendingTradeEntity pending = buildPending(userMail, request, origin, PendingReasonCode.UNKNOWN_INSTRUMENT, reason);
        pending.setInstrumentKind(instrumentKind);
        fact.accept(pending);
        persistPending(pending, origin, reason);
    }

    /** Applies a newly registered alias's stock code to an UNKNOWN_INSTRUMENT pending row before release (W-596 C3). */
    void resolveInstrument(PendingTradeEntity row, String resolvedStockCode) {
        pendingTradeRepository.findById(row.getId())
                .filter(held -> held.getStatus() == PendingTradeStatus.PENDING)
                .ifPresent(held -> {
                    held.setStockCode(resolvedStockCode);
                    held.setInstrumentKind(null);
                    AssetRequest request = asRequest(held);
                    request.setStockCode(resolvedStockCode);
                    held.setAssetRequest(request);
                    pendingTradeRepository.save(held);
                });
        row.setStockCode(resolvedStockCode);
        row.setInstrumentKind(null);
        AssetRequest request = asRequest(row);
        request.setStockCode(resolvedStockCode);
        row.setAssetRequest(request);
    }

    void restateExceedingSale(PendingTradeEntity row, SaleShortfall shortage) {
        holdingKeyLock.holdFor(HoldingKey.of(row));
        pendingTradeRepository.findById(row.getId())
                .filter(held -> held.getStatus() == PendingTradeStatus.PENDING)
                .ifPresent(held -> {
                    held.setReasonCode(PendingReasonCode.EXCEEDS_HOLDING);
                    held.setReason(shortage.heldReason());
                    stateShortfall(held, Optional.of(shortage));
                    held.setResemblesId(null);
                    pendingTradeRepository.save(held);
                });
    }

    public void holdBeforeOpening(UserMail user, AssetRequest request, FileRow row, String reason) {
        save(user, request, new Origin(HeldTradeSource.BROKER_IMPORT, TradeFlow.V2, row), PendingReasonCode.BEFORE_OPENING,
                reason, null);
    }

    public void holdWaiting(UserMail userMail, AssetRequest request, Origin origin) {
        save(userMail, request, origin, PendingReasonCode.WAITING_BEHIND,
                "Waits for the held " + request.getStockCode() + " row before it", null);
    }

    /** Holds a sale inside a buyback's window for the owner's accepted quantity (W-540f1, T2). */
    public void holdInsideTenderWindow(UserMail userMail, AssetRequest request, Origin origin, CorporateActionEntity action) {
        save(userMail, request, origin, PendingReasonCode.INSIDE_TENDER_WINDOW, openTender(action), null);
    }

    /** A sale whose stock is now known to have had a buyback open that day waits for the owner's accepted quantity (W-650d). */
    void holdInsideTenderWindowOnRelease(String id, CorporateActionEntity action) {
        holdOnRelease(id, PendingReasonCode.INSIDE_TENDER_WINDOW, openTender(action), null);
    }

    /** A buyback of a stock now known, whose event is not stored, keeps waiting: a market sale it is not (W-650d). */
    void holdBuybackWithoutEvent(PendingTradeEntity row) {
        holdOnRelease(row.getId(), PendingReasonCode.UNKNOWN_INSTRUMENT, "A buyback of " + row.getStockCode() + " on "
                + row.getTransactionDate() + ", but no stored buyback's window covers that date; record the company's buyback, then release"
                + " at POST /api/v1/me/portfolio/pending-trades/release", null);
    }

    private static String openTender(CorporateActionEntity action) {
        return "A " + action.getType() + " of " + action.getStockCode() + " is open from " + action.getWindowOpens()
                + " to " + action.getWindowSettles() + "; answer it with the accepted quantity";
    }

    /** Holds a trade that offsets a pending row of the same key, same day, opposite side, equal quantity and price (W-540f1, T3). */
    public void holdOffsettingPair(UserMail userMail, AssetRequest request, Origin origin, PendingTradeEntity offsetting) {
        holdingKeyLock.holdFor(HoldingKey.of(offsetting));
        String groupId = offsetting.getGroupId() != null ? offsetting.getGroupId() : offsetting.getId();
        if (offsetting.getGroupId() == null) {
            offsetting.setGroupId(groupId);
            pendingTradeRepository.save(offsetting);
        }
        saveLocked(userMail, request, origin, PendingReasonCode.OFFSETTING_PAIR,
                "Offsets the pending " + offsetting.getTransactionType() + " of " + offsetting.getQuantity() + " "
                        + offsetting.getStockCode() + " at " + offsetting.getPrice() + " on " + offsetting.getTransactionDate()
                        + " (pending " + offsetting.getId() + ")", offsetting.getId(), groupId);
    }

    /**
     * A pending row of the same holding key, same day, opposite side and equal quantity and price, that this trade offsets
     * (W-540f1, T3); empty when there is none.
     */
    @Transactional(readOnly = true)
    public Optional<PendingTradeEntity> offsettingPending(UserMail userMail, AssetRequest request) {
        if (request.getTransactionDate() == null || request.getQuantity() == null || request.getTransactionType() == null) {
            return Optional.empty();
        }
        return importFileReads.pendingRows(keyOf(userMail, request)).orElseGet(() -> pendingTradeRepository
                .findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(
                        userMail.getEmail(), request.getStockCode(), request.getBrokerName(), request.getAccountHolderId(),
                        PendingTradeStatus.PENDING)).stream()
                .filter(row -> request.getTransactionDate().equals(row.getTransactionDate()))
                .filter(row -> row.getTransactionType() != request.getTransactionType())
                .filter(row -> row.getTradeNature() != TradeNature.INTRADAY)
                .filter(row -> DoubleUtil.equal(row.getQuantity(), request.getQuantity()))
                .filter(row -> DoubleUtil.equal(row.getPrice(), request.getPrice()))
                .findFirst();
    }

    private String save(UserMail userMail, AssetRequest request, Origin origin, PendingReasonCode reasonCode, String reason,
                        String resemblesId) {
        return save(userMail, request, origin, reasonCode, reason, resemblesId, null);
    }

    /** Whether the same key already has a recorded trade that day, opposite side, equal quantity and price (W-540f1, T3). */
    @Transactional(readOnly = true)
    public boolean hasRecordedOffsettingTrade(UserMail userMail, AssetRequest request) {
        if (request.getTransactionDate() == null || request.getQuantity() == null || request.getTransactionType() == null) {
            return false;
        }
        TransactionType opposite = request.getTransactionType() == TransactionType.BUY
                ? TransactionType.SELL : TransactionType.BUY;
        return tradesOn(keyOf(userMail, request), request.getTransactionDate(), opposite,
                () -> transactionRepository.findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndTransactionDateAndTransactionType(
                        userMail.getEmail(), request.getStockCode(), request.getBrokerName(), request.getAccountHolderId(),
                        request.getTransactionDate(), opposite))
                .filter(trade -> DoubleUtil.equal(trade.getQuantity(), request.getQuantity()))
                .filter(trade -> DoubleUtil.equal(trade.getPrice(), request.getPrice()))
                .filter(trade -> trade.getTradeNature() != TradeNature.INTRADAY)
                .anyMatch(trade -> trade.getCorporateActionType() == null && trade.getVoidedAt() == null);
    }

    /**
     * The quantity of the day's intraday buys of the same key still held. Held rows are released in execution order, so a sale made
     * before its buy is recorded while that buy still waits (W-616).
     */
    @Transactional(readOnly = true)
    public double heldIntradayBuyQuantity(UserMail userMail, AssetRequest sale) {
        return pendingTradeRepository.findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(
                        userMail.getEmail(), sale.getStockCode(), sale.getBrokerName(), sale.getAccountHolderId(),
                        PendingTradeStatus.PENDING).stream()
                .filter(row -> row.getTradeNature() == TradeNature.INTRADAY && row.getTransactionType() == TransactionType.BUY)
                .filter(row -> sale.getTransactionDate().equals(row.getTransactionDate()))
                .mapToDouble(PendingTradeEntity::getQuantity).sum();
    }

    /** Holds a trade that offsets a recorded trade of the same key, same day, opposite side, equal quantity and price (W-540f1, T3). */
    public void holdOffsettingPair(UserMail userMail, AssetRequest request, Origin origin) {
        save(userMail, request, origin, PendingReasonCode.OFFSETTING_PAIR,
                "Offsets the " + request.getStockCode() + " trade of the same day on the other side", null);
    }

    private String save(UserMail userMail, AssetRequest request, Origin origin, PendingReasonCode reasonCode, String reason,
                        String resemblesId, String groupId) {
        holdingKeyLock.holdFor(keyOf(userMail, request));
        return saveLocked(userMail, request, origin, reasonCode, reason, resemblesId, groupId);
    }

    private String saveLocked(UserMail userMail, AssetRequest request, Origin origin, PendingReasonCode reasonCode, String reason,
                              String resemblesId, String groupId) {
        PendingTradeEntity pending = buildPending(userMail, request, origin, reasonCode, reason);
        pending.setResemblesId(resemblesId);
        pending.setGroupId(groupId);
        return persistPending(pending, origin, reason);
    }

    private PendingTradeEntity buildPending(UserMail userMail, AssetRequest request, Origin origin,
                                            PendingReasonCode reasonCode, String reason) {
        FileRow fileRow = origin.fileRow();
        PendingTradeEntity pending = new PendingTradeEntity();
        pending.setEmail(userMail.getEmail());
        pending.setStatus(PendingTradeStatus.PENDING);
        pending.setReasonCode(reasonCode);
        pending.setReason(reason);
        pending.setSource(origin.source());
        pending.setTradeFlow(origin.tradeFlow());
        pending.setIdempotencyKey(request.getIdempotencyKey());
        pending.setStockCode(request.getStockCode());
        pending.setStockName(request.getStockName());
        pending.setAssetType(request.getAssetType());
        pending.setBrokerName(request.getBrokerName());
        pending.setAccountHolderId(request.getAccountHolderId());
        pending.setTransactionType(request.getTransactionType());
        pending.setQuantity(request.getQuantity());
        pending.setPrice(request.getPrice());
        pending.setTransactionDate(request.getTransactionDate());
        pending.setAssetRequest(request);
        pending.setTradeNature(request.getTradeNature());
        pending.setProduct(request.getProduct());
        if (fileRow != null) {
            pending.setFileName(fileRow.fileName());
            pending.setFileRow(fileRow.row());
            pending.setUnitDecimals(fileRow.unitDecimals());
        }
        if (origin.source() == HeldTradeSource.BROKER_IMPORT) {
            pending.setExecutedAt(TLocalDateTime.atUtc(request.getOrderExecutionDateTime(), request.getTimezoneId()));
        }
        return pending;
    }

    private String persistPending(PendingTradeEntity pending, Origin origin, String reason) {
        PendingTradeEntity saved = pendingTradeRepository.save(pending);
        importFileReads.held(saved);
        log.info("{} trade held: {}", origin.source(), reason);
        return saved.getId();
    }

    private static String resemblance(TransactionEntity resembled, HeldTradeSource heldSource) {
        return "Resembles your " + resembled.getTransactionType() + " of " + resembled.getQuantity() + " " + resembled.getStockCode()
                + " at " + resembled.getPrice() + " on " + resembled.getTransactionDate() + " (transaction " + resembled.getId() + "), "
                + (heldSource == HeldTradeSource.BROKER_IMPORT ? "entered by hand" : "imported from a broker's file");
    }

    /** How many of this user's trades are held or waiting (W-440e3): holdings, P&L and tax read without them until answered. */
    @Transactional(readOnly = true)
    public long openCount(UserMail userMail) {
        return pendingTradeRepository.countByEmailAndStatusAndReasonCodeIn(
                userMail.getEmail(), PendingTradeStatus.PENDING, HELD_REASONS);
    }

    /** Refuses {@code action} while any row is held or waiting: what it records could take a lot out of FIFO order. */
    @Transactional(readOnly = true)
    public void requireNoneOpen(UserMail userMail, String action) {
        long open = openCount(userMail);
        if (open > 0) {
            throw new ExplainedRefusalException(open + " trades are held for your answer (" + PENDING_TRADES_ROUTE
                    + "); answer them before " + action, new WaitingTradesRefusal(WaitingTradesReason.TRADES_WAITING, open));
        }
    }

    /** Whether this stock, broker and holder currently have open held or waiting rows (W-540b3, C3). */
    @Transactional(readOnly = true)
    public boolean hasOpenFor(UserMail userMail, String stockCode, BrokerName brokerName, String accountHolderId) {
        HoldingKey key = new HoldingKey(userMail.getEmail(), stockCode, brokerName, accountHolderId);
        return importFileReads.pendingRows(key)
                .map(rows -> rows.stream().anyMatch(row -> HELD_REASONS.contains(row.getReasonCode())))
                .orElseGet(() -> pendingTradeRepository.existsByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusAndReasonCodeIn(
                        userMail.getEmail(), stockCode, brokerName, accountHolderId, PendingTradeStatus.PENDING, HELD_REASONS));
    }

    /** Refuses a V2 trade of a stock, broker and holder with rows held or waiting. */
    @Transactional(readOnly = true)
    public void requireNoneOpenFor(UserMail userMail, String stockCode, BrokerName brokerName, String accountHolderId) {
        if (hasOpenFor(userMail, stockCode, brokerName, accountHolderId)) {
            throw new BadRequestException(stockCode + " with " + brokerName + " for this account holder has trades held for"
                    + " your answer (" + PENDING_TRADES_ROUTE + "); answer them before recording another");
        }
    }

    /**
     * Why a corporate action on a stock and broker must wait: rows held or waiting there, since a held buy would miss it for good (C13a);
     * empty when there are none. An answer, not a refusal, so one stock's rows do not stop a quarter's other actions (W-734).
     */
    @Transactional(readOnly = true)
    public Optional<String> whyActionsWaitFor(String email, String stockCode, BrokerName brokerName) {
        if (!pendingTradeRepository.existsByEmailAndStockCodeAndBrokerNameAndStatusAndReasonCodeIn(
                email, stockCode, brokerName, PendingTradeStatus.PENDING, HELD_REASONS)) {
            return Optional.empty();
        }
        return Optional.of(stockCode + " with " + brokerName + " has trades held for your answer ("
                + PENDING_TRADES_ROUTE + "); answer them before performing its corporate actions");
    }

    /**
     * The row the owner may answer: one held, or the first one waiting when nothing of its stock, broker and holder is held any
     * more (a release cut short).
     */
    @Transactional(readOnly = true)
    public PendingTradeEntity answerable(UserMail userMail, String id) {
        PendingTradeEntity held = pendingTradeRepository.findByIdAndEmail(id, userMail.getEmail())
                .filter(row -> HELD_REASONS.contains(row.getReasonCode()))
                .orElseThrow(() -> new BadRequestException("No held trade " + id + " of yours"));
        if (held.getStatus() == PendingTradeStatus.SAME_TRADE) {
            throw new BadRequestException("Held trade " + id + " was already answered as the same trade");
        }
        if (held.getReasonCode() == PendingReasonCode.WAITING_BEHIND) {
            boolean firstWithNoneHeld = rowsOf(held, ANSWERABLE_REASONS).isEmpty()
                    && rowsOf(held, WAITING_REASONS).getFirst().getId().equals(id);
            if (!firstWithNoneHeld) {
                throw new BadRequestException("Held trade " + id + " waits behind a held " + held.getStockCode()
                        + " row; answer that one");
            }
        }
        return held;
    }

    /** The rows waiting behind {@code held}'s stock, broker and holder, in the import's execution order. */
    @Transactional(readOnly = true)
    public List<PendingTradeEntity> waitingBehind(PendingTradeEntity held) {
        return rowsOf(held, WAITING_REASONS);
    }

    private List<PendingTradeEntity> rowsOf(PendingTradeEntity held, Set<PendingReasonCode> reasons) {
        return pendingTradeRepository
                .findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusAndReasonCodeInOrderByExecutedAtAscFileRowAsc(
                        held.getEmail(), held.getStockCode(), held.getBrokerName(), held.getAccountHolderId(),
                        PendingTradeStatus.PENDING, reasons);
    }

    /** A waiting row that, on release, resembles a trade entered by hand: held, so the rows after it keep waiting. */
    public String holdOnRelease(String id, TransactionEntity resembled) {
        PendingTradeEntity held = pendingTradeRepository.findById(id).orElseThrow();
        return holdOnRelease(id, PendingReasonCode.RESEMBLES_RECORDED, resemblance(resembled, held.getSource()), resembled.getId());
    }

    /** A waiting row V2 refused on release: held with V2's reason, for the owner to drop or try again. */
    public String holdRefused(String id, String refusal) {
        return holdOnRelease(id, PendingReasonCode.REFUSED_ON_RELEASE, "Not recorded on release: " + refusal, null);
    }

    private String holdOnRelease(String id, PendingReasonCode reasonCode, String reason, String resemblesId) {
        PendingTradeEntity held = pendingTradeRepository.findById(id).orElseThrow();
        holdingKeyLock.holdFor(HoldingKey.of(held));
        held.setStatus(PendingTradeStatus.PENDING);
        held.setReasonCode(reasonCode);
        held.setReason(reason);
        stateShortfall(held, Optional.empty());
        held.setResemblesId(resemblesId);
        pendingTradeRepository.save(held);
        return describe(held) + " is held: " + reason;
    }

    /** Claims a still-pending row in the same transaction that records it. */
    public boolean markRecordedIfPending(PendingTradeEntity row, PendingTradeResolution resolution, String note, String correctionsJson) {
        holdingKeyLock.holdFor(HoldingKey.of(row));
        PendingTradeEntity held = pendingTradeRepository.findById(row.getId()).orElseThrow();
        if (held.getStatus() != PendingTradeStatus.PENDING) {
            return false;
        }
        held.setStatus(PendingTradeStatus.RECORDED);
        held.setResolution(resolution);
        held.setResolvedBy(held.getEmail());
        held.setResolvedAt(LocalDateTime.now(ZoneOffset.UTC));
        held.setResolutionNote(note);
        held.setResolutionCorrectionsJson(correctionsJson);
        pendingTradeRepository.save(held);
        return true;
    }

    /** The request the row is recorded through, as received; its stock as a name change since left it. */
    public static AssetRequest asRequest(PendingTradeEntity held) {
        AssetRequest request = held.getAssetRequest();
        request.setStockCode(held.getStockCode());
        request.setStockName(held.getStockName());
        request.setAccountHolderId(held.getAccountHolderId());
        return request;
    }

    /** The row as the owner finds it: its file and row, or the route it came by. */
    public static String describe(PendingTradeEntity held) {
        return held.getFileRow() == null ? "the " + held.getTradeFlow() + " trade " + held.getId()
                : "row " + held.getFileRow() + " of " + held.getFileName();
    }

    /** Erases both {@code pending_trades} and the legacy {@code held_trades} table (kept read-only until W-540m). */
    public void deleteByEmail(String email) {
        pendingTradeRepository.deleteByEmail(email);
        heldTradeRepository.deleteByEmail(email);
    }
}
