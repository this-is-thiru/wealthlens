package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateTradeRebuilds;
import com.thiru.wealthlens.portfolio.importing.dto.SheetRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.TemplateImportAnswer;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.importing.service.parser.AssetRequestParser;
import com.thiru.wealthlens.portfolio.importing.service.parser.model.SheetRow;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.CorporateActionsDue;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.dto.context.TransactionRecord;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.intake.BeforeOpening;
import com.thiru.wealthlens.portfolio.trade.service.intake.IncomingTrade;
import com.thiru.wealthlens.portfolio.trade.service.intake.IntakeRoute;
import com.thiru.wealthlens.portfolio.trade.service.intake.IntakeVerdict;
import com.thiru.wealthlens.portfolio.trade.service.intake.TradeIntake;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.transaction.ExcelHeaders;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.multipart.MultipartFile;

@Log4j2
@Service
@RequiredArgsConstructor
public class PortfolioService {

    /**
     * Returned when a submission was recognised as one already applied. Deliberately not an error:
     * a retry that reaches this has got exactly what it asked for.
     */
    public static final String REPLAYED_MESSAGE =
            "Transaction already recorded; this submission was a repeat and changed nothing";

    /** Returned on file routes when the intake holds a row for the owner's answer (W-540b3). */
    public static final String HELD_FOR_ANSWER_MESSAGE = "HELD_FOR_ANSWER";

    private final TransactionService transactionService;
    private final PortfolioRepository portfolioRepository;
    private final ProfitAndLossService profitAndLossService;
    private final TradeCorporateActions tradeCorporateActions;
    private final HeldTradeService heldTradeService;
    private final AccountHolders accountHolders;
    private final ChargeRecordingGateway chargeRecordingGateway;

    private final TradeOutcomeRecorder tradeOutcomeRecorder;
    private final TradeIntake tradeIntake;
    private final RoundedUnitsSale roundedUnitsSale;
    private final TransactionRepository transactionRepository;
    private final HoldingKeyLock holdingKeyLock;
    private final LateTradeRebuild lateTradeRebuild;
    private final ImportFileReads importFileReads;
    private final ApplicationEventPublisher eventPublisher;
    private final CoveredPeriods coveredPeriods;
    private final BeforeOpening beforeOpening;
    private final InstrumentService instrumentService;

    /** A trade entered by hand through V2: held for the owner's answer when it resembles an imported one (W-440e2). */
    @Transactional
    public String addTransactionV2(UserMail userMail, AssetRequest assetRequest) {
        return enter(userMail, assetRequest, IntakeRoute.BY_HAND, null, null);
    }

    /**
     * A broker-import row through V2 (W-440c1, W-540b3): every screen runs inside {@link TradeIntake}. Its late keys are noted
     * in {@code lateRebuilds} and rebuilt once each after the file's rows (W-540p).
     */
    @Transactional
    public String addImportedTradeV2(UserMail userMail, AssetRequest assetRequest, HeldTradeService.FileRow fileRow,
                                     LateTradeRebuilds lateRebuilds) {
        String answer = enter(userMail, assetRequest, IntakeRoute.BROKER_IMPORT, fileRow, lateRebuilds);
        if (!REPLAYED_MESSAGE.equals(answer)) {
            importFileReads.settle(assetRequest.getIdempotencyKey());
        }
        return answer;
    }

    /**
     * A sale made as {@link #addTransactionV2} makes one, for {@link SaleTrial}, whose transaction is always undone (W-957).
     *
     * @param sale its quantity null for every unit that can be sold that day
     */
    @Transactional(propagation = Propagation.MANDATORY)
    RecordedTrial recordTriedSale(UserMail userMail, AssetRequest sale) {
        applyDueActions(userMail, sale);
        List<AssetEntity> lots = saleLots(userMail, sale, saleGaps(userMail, sale));
        List<String> lotIds = lots.stream().map(AssetEntity::getId).toList();
        if (sale.getQuantity() == null) {
            sale.setQuantity(lots.stream().mapToDouble(AssetEntity::getQuantity).sum());
        }
        // A key of its own, so a sale like one just made is tried rather than taken for the same submission sent twice
        sale.setIdempotencyKey(UUID.randomUUID().toString());
        if (HELD_FOR_ANSWER_MESSAGE.equals(enter(userMail, sale, IntakeRoute.TRIED, null, null))) {
            throw TradeRefusal.of(TradeRefusalReason.WAITS_FOR_ANSWER, "This sale cannot be tried: made, it would first wait for your answer,"
                    + " as a sale inside a buyback's dates does, or one that undoes another trade of the same day");
        }
        String transactionId = transactionRepository.findByEmailAndIdempotencyKey(userMail.getEmail(), sale.getIdempotencyKey())
                .orElseThrow(() -> new IllegalStateException("The tried sale of " + sale.getStockCode() + " was not recorded")).getId();
        return new RecordedTrial(transactionId, lotIds);
    }

    /** A tried sale's own id, and the lots it could take in the order it takes them. */
    record RecordedTrial(String transactionId, List<String> lotIds) {
    }

    public record HeldTradeAttempt(String answer, boolean recorded, Optional<SaleShortfall> shortfall) {
    }

    /** Records a held trade through V2 and resolves its pending row in the same transaction. */
    @Transactional
    public HeldTradeAttempt recordHeldTrade(UserMail userMail, PendingTradeEntity held, AssetRequest assetRequest) {
        return recordPendingTrade(userMail, held, assetRequest, PendingTradeResolution.RECORD, null, null);
    }

    /** Resolves a pending trade with audit metadata in the same transaction that records its trade. */
    @Transactional
    HeldTradeAttempt recordPendingTrade(UserMail userMail, PendingTradeEntity held, AssetRequest assetRequest,
            PendingTradeResolution resolution, String note, String correctionsJson) {
        if (!heldTradeService.markRecordedIfPending(held, resolution, note, correctionsJson)) {
            return new HeldTradeAttempt("Pending trade " + held.getId() + " was already resolved", false, Optional.empty());
        }
        accountHolders.apply(userMail.getEmail(), assetRequest);
        return switch (tradeIntake.admit(new IncomingTrade(userMail, assetRequest, IntakeRoute.HELD_RELEASE))) {
            case IntakeVerdict.AlreadySettled ignored -> new HeldTradeAttempt(REPLAYED_MESSAGE, false, Optional.empty());
            case IntakeVerdict.Held waiting -> new HeldTradeAttempt(waiting.answer(), false, Optional.empty());
            case IntakeVerdict.Admitted admitted -> recordAdmittedHeldTrade(userMail, held, assetRequest);
        };
    }

    private HeldTradeAttempt recordAdmittedHeldTrade(UserMail userMail, PendingTradeEntity held, AssetRequest request) {
        List<CorporateActionEntity> applied = applyDueActions(userMail, request);
        roundedUnitsSale.sellWhatIsHeldWhenRoundingExplainsTheExcess(userMail, request, held.getUnitDecimals(), held.getFileRow());
        Optional<SaleShortfall> shortfall = held.getSource() == HeldTradeSource.BROKER_IMPORT
                ? shortfallOf(userMail, request) : Optional.empty();
        if (shortfall.isPresent()) {
            // Undo the claim and any preceding writes so the row can stay pending.
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new HeldTradeAttempt(shortfall.get().heldReason(), false, shortfall);
        }
        return new HeldTradeAttempt(record(userMail, request, IntakeRoute.HELD_RELEASE, null, null) + appliedFirst(applied),
                true, Optional.empty());
    }

    /**
     * One trade through V2, the only flow since W-416c: the V2 route, every upload row, every redrive and every answered held
     * trade pass here, whichever flow a stored row names, and the intake's checks for its route decide whether it is recorded now
     * (W-540a, W-540b3).
     */
    private String enter(UserMail userMail, AssetRequest assetRequest, IntakeRoute route, HeldTradeService.FileRow fileRow,
                         LateTradeRebuilds lateRebuilds) {
        accountHolders.apply(userMail.getEmail(), assetRequest);
        return switch (tradeIntake.admit(new IncomingTrade(userMail, assetRequest, route, fileRow))) {
            case IntakeVerdict.AlreadySettled ignored -> REPLAYED_MESSAGE;
            case IntakeVerdict.Held held -> held.answer();
            case IntakeVerdict.Admitted admitted -> {
                List<CorporateActionEntity> applied = applyDueActions(userMail, assetRequest);
                String answer = record(userMail, assetRequest, route, fileRow, lateRebuilds);
                yield HELD_FOR_ANSWER_MESSAGE.equals(answer) ? answer : answer + appliedFirst(applied);
            }
        };
    }

    /**
     * The splits, bonuses and demergers due before the trade, applied first instead of holding the trade back (W-540d3c,
     * Q-d3c-1 a; W-540 C5): {@code portfolio.event} applies them, in order, in this transaction, so a failed apply refuses the trade.
     */
    private List<CorporateActionEntity> applyDueActions(UserMail userMail, AssetRequest assetRequest) {
        List<CorporateActionEntity> due = tradeCorporateActions.dueActions(userMail, assetRequest.getStockCode(),
                assetRequest.getTransactionDate(), assetRequest.getBrokerName());
        if (!due.isEmpty()) {
            eventPublisher.publishEvent(new CorporateActionsDue(userMail.getEmail(), assetRequest.getBrokerName(),
                    due.stream().map(CorporateActionEntity::getId).toList()));
        }
        return due;
    }

    /** The actions a trade applied first, named in its answer by ex-date (Q-d3c-4 a, W-540e3); nothing when there were none. */
    private static String appliedFirst(List<CorporateActionEntity> applied) {
        return applied.isEmpty() ? "" : "; applied first: " + applied.stream()
                .map(action -> action.getType() + " " + action.getExDate()).collect(Collectors.joining(", "));
    }

    private String record(UserMail userMail, AssetRequest assetRequest, IntakeRoute route, HeldTradeService.FileRow fileRow,
                          LateTradeRebuilds lateRebuilds) {
        // One key's trades run one at a time, so a late-trade rebuild cannot race another of the same key (W-547).
        HoldingKey key = new HoldingKey(userMail.getEmail(), assetRequest.getStockCode(),
                assetRequest.getBrokerName(), assetRequest.getAccountHolderId());
        holdingKeyLock.holdFor(key);
        return heldBeforeOpening(userMail, assetRequest, route, fileRow)
                .orElseGet(() -> recordUnderLock(userMail, assetRequest, route, fileRow, lateRebuilds, key));
    }

    /** Re-checks {@link BeforeOpening} under the key lock so an opening committed after intake is never double-counted (W-603 C2). */
    private Optional<String> heldBeforeOpening(UserMail userMail, AssetRequest assetRequest, IntakeRoute route,
                                               HeldTradeService.FileRow fileRow) {
        return beforeOpening.examine(new IncomingTrade(userMail, assetRequest, route, fileRow))
                .filter(IntakeVerdict.Held.class::isInstance)
                .map(verdict -> ((IntakeVerdict.Held) verdict).answer());
    }

    private String recordUnderLock(UserMail userMail, AssetRequest assetRequest, IntakeRoute route,
                                   HeldTradeService.FileRow fileRow, LateTradeRebuilds lateRebuilds, HoldingKey key) {
        boolean deliverySale = isDeliverySale(assetRequest);
        List<Range> gaps = deliverySale ? saleGaps(userMail, assetRequest) : List.of();
        List<AssetEntity> saleLots = deliverySale ? saleLots(userMail, assetRequest, gaps) : List.of();
        Optional<Range> gap = CoverageTimeline.blockingGapBefore(gaps, assetRequest.getTransactionDate());
        if (route == IntakeRoute.BROKER_IMPORT && deliverySale
                && holdIfExceedsHolding(userMail, assetRequest, fileRow, saleLots, gap)) {
            return HELD_FOR_ANSWER_MESSAGE;
        }
        TransactionRecord record = route == IntakeRoute.BROKER_IMPORT ? recordImportedTransaction(userMail, assetRequest)
                : transactionService.recordTransaction(userMail, assetRequest, TradeFlow.V2);
        if (record.replay()) {
            return REPLAYED_MESSAGE;
        }
        String transactionId = record.transactionId();

        String answer = applyTrade(userMail, assetRequest, transactionId, saleLots, gap);
        // A trade dated before its key's last recorded trade rebuilds the key, in this transaction (W-540d2c). A bulk route
        // notes the key and rebuilds it once after all its rows instead of once per row (W-540p) — except a trade before an action
        // already performed on the key, which rebuilds at once so the route's later rows see the action applied to it.
        if (lateRebuilds == null
                || lateTradeRebuild.hasPerformedActionAfter(userMail, key, assetRequest.getTransactionDate())) {
            lateTradeRebuild.rebuildIfLate(userMail, assetRequest);
        } else if (lateTradeRebuild.isLate(userMail, key, assetRequest.getTransactionDate())) {
            lateRebuilds.note(key, assetRequest.getTransactionDate());
        }
        if (route == IntakeRoute.BROKER_IMPORT) {
            importFileReads.recorded(key, assetRequest.getTransactionDate());
        }
        return answer;
    }

    private String applyTrade(UserMail userMail, AssetRequest assetRequest, String transactionId, List<AssetEntity> saleLots,
                              Optional<Range> gap) {
        return switch (assetRequest.getTransactionType()) {
            case BUY -> {
                if (isIntraday(assetRequest)) {
                    priceIntraday(userMail, transactionId, assetRequest);
                    yield "Intraday buy recorded, no holding made";
                }
                buyStockV2(userMail, transactionId, assetRequest);
                yield "Stock buy added to portfolio";
            }
            case SELL -> {
                if (isIntraday(assetRequest)) {
                    requireSameDayIntradayBuy(userMail, assetRequest);
                    priceIntraday(userMail, transactionId, assetRequest);
                    yield "Intraday sell recorded, no holding changed";
                }
                sellStockV2(userMail, transactionId, assetRequest, saleLots, gap);
                yield "Stock sell updated in portfolio and profit and loss updated in profit and loss";
            }
        };
    }

    private TransactionRecord recordImportedTransaction(UserMail userMail, AssetRequest request) {
        TransactionEntity trade = transactionService.recordNewImportTrade(userMail, request);
        importFileReads.transactionCreated(trade);
        return TransactionRecord.created(trade.getId());
    }

    /** A trade's nature; a row stored before W-540j names none and is delivery. */
    private static boolean isIntraday(AssetRequest assetRequest) {
        return assetRequest.getTradeNature() == TradeNature.INTRADAY;
    }

    /**
     * An intraday sale squares off the same day's intraday buys of the same key, never more than they bought; anything else is
     * refused (W-540j J2), since an intraday sale makes and sells no lot. It runs after the sale is recorded in this transaction,
     * so the day's sells include it, and a refusal rolls it back.
     */
    private void requireSameDayIntradayBuy(UserMail userMail, AssetRequest assetRequest) {
        List<TransactionEntity> day = transactionRepository
                .findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndTransactionDateAndTradeNature(userMail.getEmail(),
                        assetRequest.getStockCode(), assetRequest.getBrokerName(), assetRequest.getAccountHolderId(),
                        assetRequest.getTransactionDate(), TradeNature.INTRADAY).stream()
                .filter(row -> row.getVoidedAt() == null).toList();
        double bought = day.stream().filter(row -> row.getTransactionType() == TransactionType.BUY)
                .mapToDouble(TransactionEntity::getQuantity).sum() + heldTradeService.heldIntradayBuyQuantity(userMail, assetRequest);
        double sold = day.stream().filter(row -> row.getTransactionType() == TransactionType.SELL)
                .mapToDouble(TransactionEntity::getQuantity).sum();
        if (bought == 0) {
            throw TradeRefusal.of(TradeRefusalReason.SAME_DAY_SALE_WITHOUT_BUY, "An intraday sell of " + assetRequest.getStockCode()
                    + " has no same-day intraday buy of the same key to square off; only squared-off pairs are recorded");
        }
        if (sold > bought) {
            throw TradeRefusal.of(TradeRefusalReason.SAME_DAY_SALE_WITHOUT_BUY, "An intraday sell of " + assetRequest.getQuantity() + " " + assetRequest.getStockCode()
                    + " exceeds the day's intraday buys (" + bought + " bought, " + (sold - assetRequest.getQuantity())
                    + " already sold); only squared-off pairs"
                    + " are recorded");
        }
    }

    /**
     * Batch multi-row write: parses a spreadsheet and records each row through V2 — a lot per buy, a priced sale (W-416b,
     * D-1186 C2a) — atomically in one PostgreSQL transaction (W-337e, D-949).
     */
    @Transactional
    public TemplateImportAnswer importTemplate(UserMail userMail, String quarter, MultipartFile file) {
        AssetRequestParser assetRequestParser = new AssetRequestParser(quarter);
        List<SheetRow<AssetRequest>> trades = assetRequestParser.parse(file);
        List<String> writtenHolders = namedHolders(userMail, trades);

        Map<String, Integer> equalRowsSoFar = new HashMap<>();
        int repeated = 0;
        int held = 0;
        // A bulk sheet's late keys are collected and rebuilt once each at the end, not once per row (W-540p).
        LateTradeRebuilds lateRebuilds = new LateTradeRebuilds();
        for (int place = 0; place < trades.size(); place++) {
            AssetRequest assetRequest = trades.get(place).request();
            // A row is its trade and how many equal rows came before it in this file: two equal rows are two trades
            // (W-275), and a later file holding the same trade — other bytes, an overlapping export — records it once
            // (W-440a). Unique across users, as the index is, since the user is in the fingerprint.
            String trade = TradeFingerprint.ofRow(userMail.getEmail(), assetRequest, writtenHolders.get(place));
            int occurrence = equalRowsSoFar.merge(trade, 1, Integer::sum);
            List<String> earlierKeys = TradeFingerprint.ofRowBeforeW505b(userMail.getEmail(), assetRequest, writtenHolders.get(place))
                    .stream().map(earlier -> "upload-trade:" + earlier + ":" + occurrence).toList();
            assetRequest.setIdempotencyKey(heldTradeService.keyKnownBy(userMail, "upload-trade:" + trade + ":" + occurrence, earlierKeys));
            String outcome = uploadTrade(userMail, assetRequest,
                    new HeldTradeService.FileRow(file.getOriginalFilename(), trades.get(place).row(), null), lateRebuilds);
            if (REPLAYED_MESSAGE.equals(outcome)) {
                repeated++;
            } else if (HELD_FOR_ANSWER_MESSAGE.equals(outcome)) {
                held++;
            }
        }
        rebuildLateKeys(userMail, lateRebuilds);

        return new TemplateImportAnswer(trades.size() - repeated - held, repeated, held);
    }

    /** {@link #importTemplate} answered as a sentence, for the front end that reads one (removed with its route by W-724). */
    @Transactional
    public String uploadTransactions(UserMail userMail, String quarter, MultipartFile file) {
        TemplateImportAnswer answer = importTemplate(userMail, quarter, file);
        return "From " + file.getOriginalFilename() + ", quarter " + quarter + ": " + answer.recorded() + " recorded, "
                + answer.alreadyRecorded() + " already recorded by an earlier upload"
                + (answer.held() == 0 ? "" : ", " + answer.held() + " held for your answer at GET /api/v1/me/portfolio/pending-trades");
    }

    /**
     * Each row's holder as its cell names it, matched to the register before any row is recorded, so a name the account has not
     * registered refuses the whole sheet (W-502a, D-1273). The cells as written are returned: a row's idempotency key is made from
     * them, as it was before the register, so a sheet sent again is still recognised.
     */
    private List<String> namedHolders(UserMail userMail, List<SheetRow<AssetRequest>> trades) {
        List<String> written = new ArrayList<>();
        for (SheetRow<AssetRequest> trade : trades) {
            AssetRequest request = trade.request();
            written.add(request.getAccountHolder());
            AccountHolderEntity holder = holderOf(userMail, trade);
            request.setAccountHolderId(holder.getId());
            request.setAccountHolder(holder.getName());
        }
        return written;
    }

    private AccountHolderEntity holderOf(UserMail userMail, SheetRow<AssetRequest> trade) {
        try {
            return accountHolders.byName(userMail.getEmail(), trade.request().getAccountHolder(), "Row " + trade.row());
        } catch (BadRequestException notRegistered) {
            throw SheetRefusal.atCell(SheetRefusal.Reason.PERSON_NOT_REGISTERED, trade.row(), ExcelHeaders.ACCOUNT_HOLDER,
                    notRegistered.getMessage());
        }
    }

    /** One upload row through V2's processing (W-416b, W-540b3); a refusal names the spreadsheet's row (W-861). */
    private String uploadTrade(UserMail userMail, AssetRequest assetRequest, HeldTradeService.FileRow fileRow,
                               LateTradeRebuilds lateRebuilds) {
        try {
            return enter(userMail, assetRequest, IntakeRoute.UPLOAD, fileRow, lateRebuilds);
        } catch (IllegalArgumentException refused) {
            throw SheetRefusal.ofTrade(fileRow.row(), refused);
        }
    }

    /**
     * Rebuilds each key a bulk route recorded a late trade for, once per key, in {@link HoldingKey#READING_ORDER} under its lock
     * (W-540p). Called after the route's rows, so a key with many late rows is replayed once instead of once per row.
     */
    @Transactional
    public void rebuildLateKeys(UserMail userMail, LateTradeRebuilds lateRebuilds) {
        rebuildLateKeys(userMail, lateRebuilds, false);
    }

    @Transactional
    public void rebuildLateKeys(UserMail userMail, LateTradeRebuilds lateRebuilds, boolean holdOnRefusal) {
        for (Map.Entry<HoldingKey, LocalDate> late : lateRebuilds.inReadingOrder()) {
            holdingKeyLock.holdFor(late.getKey());
            lateTradeRebuild.rebuildLate(userMail, late.getKey(), late.getValue(), holdOnRefusal);
        }
    }


    /**
     * The V2 buy: the charge is computed <b>before</b> the lot is written so the computed total can become the cost basis.
     */
    public void buyStockV2(UserMail userMail, String transactionId, AssetRequest assetRequest) {

        String email = userMail.getEmail();
        assetRequest.setEmail(email);
        AssetEntity assetEntity = assetRequest.asAsset();

        // Priced before the lot is written. The other order works right up until the computed total
        // becomes the cost basis, at which point the saved lot carries the figure the user typed.
        var profitLossContext = buyContext(transactionId, assetRequest);
        Optional<ChargeComputation> computation = chargeRecordingGateway.record(userMail, profitLossContext);
        applyComputedCostBasis(assetEntity, computation);

        // Handed on rather than recomputed, so the engine runs once per trade.
        profitAndLossService.updateProfitAndLoss(userMail, profitLossContext, computation);

        assetEntity.getBuyTransactionIds().add(transactionId);
        portfolioRepository.save(assetEntity);
    }

    /**
     * Replaces the user-entered charge with the engine's (AC-10).
     *
     * <p>An absent computation, or one with no figure ({@link ChargeComputation#hasFigure}, W-223), leaves
     * the entered figure alone rather than zeroing it. The engine declines for reasons that say nothing about whether the trade cost anything — no rate card for
     * the period, a scheme with no profile — and overwriting a real cost with zero
     * because we could not price it would be worse than keeping an estimate.
     *
     * <p>{@code brokerCharges} stays on {@code AssetRequest} deliberately: existing clients keep
     * sending it and keep working, it simply stops being read. Removing it is a later release.
     */
    private void applyComputedCostBasis(AssetEntity assetEntity, Optional<ChargeComputation> computation) {
        computation.filter(ChargeComputation::hasFigure)
                .ifPresent(computed -> assetEntity.setBrokerCharges(computed.total()));
    }

    private static ProfitLossContext buyContext(String transactionId, AssetRequest assetRequest) {
        return new ProfitLossContext(transactionId, assetRequest.getQuantity(), assetRequest.getTransactionDate(),
                assetRequest.getPrice(), assetRequest.getStockCode(), assetRequest.getBrokerName(),
                assetRequest.getExchangeName(), assetRequest.getAssetType(), TransactionType.BUY, null,
                assetRequest.getAccountHolderId(), Collections.emptyList(),
                assetRequest.getSegment());
    }

    public void sellStockV2(UserMail userMail, String transactionId, AssetRequest assetRequest) {

        List<Range> gaps = saleGaps(userMail, assetRequest);
        sellStockV2(userMail, transactionId, assetRequest, saleLots(userMail, assetRequest, gaps),
                CoverageTimeline.blockingGapBefore(gaps, assetRequest.getTransactionDate()));
    }

    private List<Range> saleGaps(UserMail userMail, AssetRequest request) {
        return coveredPeriods.blockingGaps(userMail.getEmail(), request.getBrokerName(), request.getAccountHolderId());
    }

    private List<AssetEntity> saleLots(UserMail userMail, AssetRequest request, List<Range> gaps) {
        List<AssetEntity> lots = portfolioRepository.findEligibleHoldingsForSell(userMail.getEmail(), request.getStockCode(),
                request.getBrokerName(), request.getAccountHolderId(), request.getSegment(), request.getTransactionDate());
        return CoveredPeriods.lotsAfterGap(lots, gaps, request.getTransactionDate());
    }

    private boolean holdIfExceedsHolding(UserMail userMail, AssetRequest request, HeldTradeService.FileRow fileRow,
                                         List<AssetEntity> lots, Optional<Range> gap) {
        if (fileRow.unitDecimals() != null) {
            roundedUnitsSale.sellWhatIsHeldWhenRoundingExplainsTheExcess(request, fileRow.unitDecimals(), fileRow.row(), lots);
        }
        Optional<SaleShortfall> shortfall = shortfallOf(request, lots, gap);
        shortfall.ifPresent(shortage -> heldTradeService.holdExceedingSale(userMail, request,
                new HeldTradeService.Origin(HeldTradeSource.BROKER_IMPORT, TradeFlow.V2, fileRow), shortage));
        return shortfall.isPresent();
    }

    private void sellStockV2(UserMail userMail, String transactionId, AssetRequest assetRequest, List<AssetEntity> stockEntities,
                             Optional<Range> gap) {
        shortfallOf(assetRequest, stockEntities, gap).ifPresent(shortage -> {
            throw TradeRefusal.shortOfShares(shortage.facts(), "Not enough " + assetRequest.getSegment() + " holdings of " + assetRequest.getStockCode()
                    + " to sell: " + (gap.isPresent() ? shortage.heldReason()
                            : SaleShortfall.wholeOrDecimal(shortage.held()) + " held, "
                                    + SaleShortfall.wholeOrDecimal(shortage.sold()) + " sold"));
        });
        allocateSaleV2(userMail, transactionId, stockEntities, assetRequest);

        List<String> updatedStockEntities = TCollectionUtil.applyMap(stockEntities, PortfolioService::hasNothingLeft, AssetEntity::getId);
        portfolioRepository.saveAll(stockEntities);

        if (!updatedStockEntities.isEmpty()) {
            portfolioRepository.deleteAllById(updatedStockEntities);
        }
    }

    /** The shortfall on a prepared delivery sale, using the same lots that V2 can sell. */
    public Optional<SaleShortfall> shortfallOf(UserMail userMail, AssetRequest request) {
        if (!isDeliverySale(request)) {
            return Optional.empty();
        }
        List<Range> gaps = saleGaps(userMail, request);
        return shortfallOf(request, saleLots(userMail, request, gaps),
                CoverageTimeline.blockingGapBefore(gaps, request.getTransactionDate()));
    }

    private static boolean isDeliverySale(AssetRequest request) {
        return request.getTransactionType() == TransactionType.SELL && !isIntraday(request);
    }

    private static Optional<SaleShortfall> shortfallOf(AssetRequest request, List<AssetEntity> lots, Optional<Range> gap) {
        double held = TCollectionUtil.mapToDouble(lots, AssetEntity::getQuantity).sum();
        double sold = request.getQuantity();
        if (lots.isEmpty() || held < sold && !DoubleUtil.equal(held, sold)) {
            return Optional.of(new SaleShortfall(request.getTransactionDate(), held, sold, gap));
        }
        return Optional.empty();
    }

    public void allocateSaleV2(UserMail userMail, String transactionId, List<AssetEntity> stockEntities, AssetRequest assetRequest) {

        List<TradeOutcomeRecorder.MatchedLot> matchedLots =
                SaleApportionment.match(stockEntities, assetRequest.getQuantity(), transactionId);
        List<BuyContext> buyContexts = tradeOutcomeRecorder.lotsOf(userMail, matchedLots);
        // Priced here and handed on, so the engine runs once and the computed charge reaches the period's summary.
        var profitLossContext = toProfitLossContext(assetRequest, buyContexts, transactionId);
        Optional<ChargeComputation> computation = chargeRecordingGateway.record(userMail, profitLossContext);
        // The itemised capital-gains rows. Deliberately after the pricing call, because
        // the sell charge has to exist before it can be pro-rated across the lots it was matched to;
        // and before the P&L, which folds these rows' charges and net profit rather than computing
        // them a second time (W-169).
        List<TradeOutcomeContext> rows =
                tradeOutcomeRecorder.record(userMail, assetRequest, transactionId, matchedLots, computation);
        profitAndLossService.recordSale(userMail, profitLossContext, computation, rows);
    }

    /**
     * Records what an intraday trade was charged and folds it into the year's charge summary; it makes no lot and no gain (W-615). A
     * broker file writes every trade under the delivery segment, so the segment priced is the trade's nature, not the one it names.
     */
    private void priceIntraday(UserMail userMail, String transactionId, AssetRequest request) {
        var context = new ProfitLossContext(transactionId, request.getQuantity(), request.getTransactionDate(), request.getPrice(),
                request.getStockCode(), request.getBrokerName(), request.getExchangeName(), request.getAssetType(),
                request.getTransactionType(), request.getCorporateActionType(), request.getAccountHolderId(), List.of(),
                TradeSegment.INTRADAY);
        Optional<ChargeComputation> computation = chargeRecordingGateway.record(userMail, context);
        if (request.getTransactionType() == TransactionType.BUY) {
            profitAndLossService.updateProfitAndLoss(userMail, context, computation);
        } else {
            profitAndLossService.recordSaleCharges(userMail, context, computation);
        }
    }

    /** Prices a staged transaction without writing lots, outcome rows or gains. */
    public void priceOpeningBackfill(UserMail user, AssetRequest request, String transactionId,
                             Supplier<List<BuyContext>> saleLots) {
        if (isIntraday(request)) {
            if (request.getTransactionType() == TransactionType.SELL) {
                requireSameDayIntradayBuy(user, request);
            }
            priceIntraday(user, transactionId, request);
            return;
        }
        if (request.getTransactionType() == TransactionType.BUY) {
            var context = buyContext(transactionId, request);
            profitAndLossService.updateProfitAndLoss(user, context, chargeRecordingGateway.record(user, context));
            return;
        }
        var context = toProfitLossContext(request, saleLots.get(), transactionId);
        profitAndLossService.recordSaleCharges(user, context, chargeRecordingGateway.record(user, context));
    }

    private static ProfitLossContext toProfitLossContext(AssetRequest assetRequest, List<BuyContext> buyContexts, String transactionId) {


        double sellQuantity = assetRequest.getQuantity();
        LocalDate sellDate = assetRequest.getTransactionDate();
        double price = assetRequest.getPrice();
        String accountHolderId = assetRequest.getAccountHolderId();
        String stockCode = assetRequest.getStockCode();
        BrokerName brokerName = assetRequest.getBrokerName();

        return new ProfitLossContext(transactionId, sellQuantity, sellDate, price, stockCode, brokerName, assetRequest.getExchangeName(),
                assetRequest.getAssetType(), TransactionType.SELL, assetRequest.getCorporateActionType(), accountHolderId, buyContexts,
                assetRequest.getSegment());
    }

    public List<AssetEntity> stocksForCorporateActions(String email, String stockCode, LocalDate recordDate) {
        return portfolioRepository.findByEmailAndStockCodeAndTransactionDateBefore(email, stockCode, recordDate);
    }

    public void saveCorporateActionProcessedStocks(List<AssetEntity> stocks) {
        instrumentService.requireTypes(stocks);
        portfolioRepository.saveAll(stocks);
    }

    /** Splits a parent lot's remaining buy charges and breakdown into its demerged child lot (W-474). */
    public void splitBuyChargesForDemerger(AssetEntity parent, AssetEntity child, double secondaryPricePercentage) {
        tradeOutcomeRecorder.splitBuyChargesForDemerger(parent, child, secondaryPricePercentage);
    }

    /**
     * Quantities on the sell path are compared within {@link DoubleUtil}'s tolerance, never exactly: fractional units
     * summed as doubles drift (0.1 + 0.7 is 0.7999999999999999), which refused a full sale and left 1e-17-unit lots
     * behind (W-274).
     */
    static boolean takesWholeLot(double sellQuantity, double lotQuantity) {
        return sellQuantity >= lotQuantity || DoubleUtil.equal(sellQuantity, lotQuantity);
    }

    static boolean isLeftToSell(double sellQuantity) {
        return sellQuantity > 0 && !DoubleUtil.equal(sellQuantity, 0);
    }

    static boolean hasNothingLeft(AssetEntity lot) {
        return DoubleUtil.equal(0, lot.getQuantity());
    }

}
