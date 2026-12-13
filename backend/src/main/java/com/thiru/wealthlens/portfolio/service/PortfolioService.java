package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.CorporateActionsDue;
import com.thiru.wealthlens.portfolio.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.context.TransactionRecord;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.intake.IncomingTrade;
import com.thiru.wealthlens.portfolio.service.intake.IntakeRoute;
import com.thiru.wealthlens.portfolio.service.intake.IntakeVerdict;
import com.thiru.wealthlens.portfolio.service.intake.TradeIntake;
import com.thiru.wealthlens.portfolio.service.parser.AssetRequestParser;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.shared.dto.RedriveResult;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Log4j2
@Service
@RequiredArgsConstructor
public class PortfolioService {

    /**
     * Returned when a submission was recognised as one already applied. Deliberately not an error:
     * a retry that reaches this has got exactly what it asked for.
     */
    static final String REPLAYED_MESSAGE =
            "Transaction already recorded; this submission was a repeat and changed nothing";

    /** Returned on file routes when the intake holds a row for the owner's answer (W-540b3). */
    public static final String HELD_FOR_ANSWER_MESSAGE = "HELD_FOR_ANSWER";

    private final TransactionService transactionService;
    private final PortfolioRepository portfolioRepository;
    private final ProfitAndLossService profitAndLossService;
    private final TransactionRepository transactionRepository;
    private final TemporaryTransactionService temporaryTransactionService;
    private final HeldTradeService heldTradeService;
    private final AccountHolders accountHolders;
    private final ChargeRecordingGateway chargeRecordingGateway;

    private final TradeOutcomeRecorder tradeOutcomeRecorder;
    private final PlatformTransactionManager transactionManager;
    private final TradeIntake tradeIntake;
    private final RoundedUnitsSale roundedUnitsSale;
    private final HoldingKeyLock holdingKeyLock;
    private final LateTradeRebuild lateTradeRebuild;
    private final ApplicationEventPublisher eventPublisher;

    /** A trade entered by hand through V2: held for the owner's answer when it resembles an imported one (W-440e2). */
    @Transactional
    public String addTransactionV2(UserMail userMail, AssetRequest assetRequest) {
        return enter(userMail, assetRequest, IntakeRoute.BY_HAND, null);
    }

    /** A broker-import row through V2 (W-440c1, W-540b3): every screen runs inside {@link TradeIntake}. */
    @Transactional
    public String addImportedTradeV2(UserMail userMail, AssetRequest assetRequest, HeldTradeService.FileRow fileRow) {
        return enter(userMail, assetRequest, IntakeRoute.BROKER_IMPORT, fileRow);
    }

    /**
     * A held trade recorded through V2, whichever flow it records (W-440e1, W-440e2, W-416c): it leaves {@code held_trades} in the transaction
     * that records it, so a refusal keeps it held. Not through the routes, which refuse its stock while rows of it wait.
     */
    @Transactional
    public String recordHeldTrade(UserMail userMail, String heldTradeId, AssetRequest assetRequest) {
        heldTradeService.remove(heldTradeId);
        return enter(userMail, assetRequest, IntakeRoute.HELD_RELEASE, null);
    }

    /**
     * Records a pending trade resolved via {@code /pending-trades} with explicit resolution audit metadata in the same
     * transaction, so any refusal rolls back and leaves the row {@code PENDING} (W-540b2).
     */
    @Transactional
    public String recordPendingTrade(UserMail userMail, String pendingTradeId, AssetRequest assetRequest,
                                     PendingTradeResolution resolution, String note, String correctionsJson) {
        heldTradeService.markRecorded(pendingTradeId, userMail.getEmail(), resolution, note, correctionsJson);
        return enter(userMail, assetRequest, IntakeRoute.HELD_RELEASE, null);
    }

    /**
     * One trade through V2, the only flow since W-416c: the V2 route, every upload row, every redrive and every answered held
     * trade pass here, whichever flow a stored row names, and the intake's checks for its route decide whether it is recorded now
     * (W-540a, W-540b3).
     */
    private String enter(UserMail userMail, AssetRequest assetRequest, IntakeRoute route, HeldTradeService.FileRow fileRow) {
        accountHolders.apply(userMail.getEmail(), assetRequest);
        return switch (tradeIntake.admit(new IncomingTrade(userMail, assetRequest, route, fileRow))) {
            case IntakeVerdict.AlreadySettled ignored -> REPLAYED_MESSAGE;
            case IntakeVerdict.Held held -> held.answer();
            case IntakeVerdict.Admitted admitted -> {
                List<CorporateActionEntity> applied = applyDueActions(userMail, assetRequest);
                if (fileRow != null && fileRow.unitDecimals() != null) {
                    roundedUnitsSale.sellWhatIsHeldWhenRoundingExplainsTheExcess(
                            userMail, assetRequest, fileRow.unitDecimals(), fileRow.row());
                }
                yield record(userMail, assetRequest) + appliedFirst(applied);
            }
        };
    }

    /**
     * The splits, bonuses and demergers due before the trade, applied first instead of holding the trade back (W-540d3c,
     * Q-d3c-1 a; W-540 C5): {@code corporate} applies them, in order, in this transaction, so a failed apply refuses the trade.
     */
    private List<CorporateActionEntity> applyDueActions(UserMail userMail, AssetRequest assetRequest) {
        List<CorporateActionEntity> due = temporaryTransactionService.dueActions(userMail, assetRequest.getStockCode(),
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

    private String record(UserMail userMail, AssetRequest assetRequest) {
        TransactionType transactionType = assetRequest.getTransactionType();
        // One key's trades run one at a time, so a late-trade rebuild cannot race another of the same key (W-547).
        holdingKeyLock.holdFor(new HoldingKey(userMail.getEmail(), assetRequest.getStockCode(),
                assetRequest.getBrokerName(), assetRequest.getAccountHolderId()));
        // Add transaction
        TransactionRecord record = transactionService.recordTransaction(userMail, assetRequest, TradeFlow.V2);
        if (record.replay()) {
            return REPLAYED_MESSAGE;
        }
        String transactionId = record.transactionId();

        String answer = switch (transactionType) {
            case BUY -> {
                buyStockV2(userMail, transactionId, assetRequest);
                yield "Stock buy added to portfolio";
            }
            case SELL -> {
                sellStockV2(userMail, transactionId, assetRequest);
                yield "Stock sell updated in portfolio and profit and loss updated in profit and loss";
            }
        };
        // A trade dated before its key's last recorded trade rebuilds the key, in this transaction (W-540d2c).
        lateTradeRebuild.rebuildIfLate(userMail, assetRequest);
        return answer;
    }

    /**
     * Batch multi-row write: parses a spreadsheet and records each row through V2 — a lot per buy, a priced sale (W-416b,
     * D-1186 C2a) — atomically in one PostgreSQL transaction (W-337e, D-949).
     */
    @Transactional
    public String uploadTransactions(UserMail userMail, String quarter, MultipartFile file) {
        AssetRequestParser assetRequestParser = new AssetRequestParser(quarter);
        List<AssetRequest> assetRequests = assetRequestParser.parse(file);
        List<String> writtenHolders = namedHolders(userMail, assetRequests);

        Map<String, Integer> equalRowsSoFar = new HashMap<>();
        int repeated = 0;
        int held = 0;
        for (int row = 0; row < assetRequests.size(); row++) {
            AssetRequest assetRequest = assetRequests.get(row);
            // A row is its trade and how many equal rows came before it in this file: two equal rows are two trades
            // (W-275), and a later file holding the same trade — other bytes, an overlapping export — records it once
            // (W-440a). Unique across users, as the index is, since the user is in the fingerprint.
            String trade = TradeFingerprint.ofRow(userMail.getEmail(), assetRequest, writtenHolders.get(row));
            int occurrence = equalRowsSoFar.merge(trade, 1, Integer::sum);
            List<String> earlierKeys = TradeFingerprint.ofRowBeforeW505b(userMail.getEmail(), assetRequest, writtenHolders.get(row))
                    .stream().map(earlier -> "upload-trade:" + earlier + ":" + occurrence).toList();
            assetRequest.setIdempotencyKey(heldTradeService.keyKnownBy(userMail, "upload-trade:" + trade + ":" + occurrence, earlierKeys));
            String outcome = uploadTrade(userMail, assetRequest,
                    new HeldTradeService.FileRow(file.getOriginalFilename(), row + 1, null));
            if (REPLAYED_MESSAGE.equals(outcome)) {
                repeated++;
            } else if (HELD_FOR_ANSWER_MESSAGE.equals(outcome)) {
                held++;
            }
        }

        int recorded = assetRequests.size() - repeated - held;
        String answer = "From " + file.getOriginalFilename() + ", quarter " + quarter + ": " + recorded + " recorded, "
                + repeated + " already recorded by an earlier upload"
                + (held == 0 ? "" : ", " + held + " held for your answer at GET /api/v1/me/portfolio/held-trades");
        return answer;
    }

    /**
     * Each row's holder as its cell names it, matched to the register before any row is recorded, so a name the account has not
     * registered refuses the whole sheet (W-502a, D-1273). The cells as written are returned: a row's idempotency key is made from
     * them, as it was before the register, so a sheet sent again is still recognised.
     */
    private List<String> namedHolders(UserMail userMail, List<AssetRequest> assetRequests) {
        List<String> written = new ArrayList<>();
        for (int row = 0; row < assetRequests.size(); row++) {
            AssetRequest request = assetRequests.get(row);
            written.add(request.getAccountHolder());
            AccountHolderEntity holder = accountHolders.byName(userMail.getEmail(), request.getAccountHolder(), "Trade " + (row + 1));
            request.setAccountHolderId(holder.getId());
            request.setAccountHolder(holder.getName());
        }
        return written;
    }

    /**
     * One upload row through V2's processing (W-416b, W-540b3); a refusal names the trade, numbered by its place among the sheet's
     * trades — the upload does not know the sheet's row (W-277 C2a).
     */
    private String uploadTrade(UserMail userMail, AssetRequest assetRequest, HeldTradeService.FileRow fileRow) {
        try {
            return enter(userMail, assetRequest, IntakeRoute.UPLOAD, fileRow);
        } catch (IllegalArgumentException refused) {
            throw new BadRequestException("Trade " + fileRow.row() + ": " + refused.getMessage());
        }
    }

    /**
     * Reads all TEMPORARY transactions for a user and re-processes each through V2, whichever flow it records (W-416c).
     * Each item is a transaction of its own (W-470 R1a, D-1293): it records the trade, applies it and removes its
     * temporary, or does none of these. A trade the rules refuse fails its own item, leaving its temporary as it was, and
     * the rest go on (W-281 C2a); any other failure stops the redrive with the items before it kept whole, so a redrive
     * run again carries on from the temporaries left.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public RedriveResult redriveTemporaryTransactions(UserMail userMail) {

        List<TransactionEntity> userTemporaryTransactions = temporaryTransactionService.getAllTemporaryTransactions(userMail);

        List<String> succeeded = new ArrayList<>();
        Map<String, String> failed = new HashMap<>();
        List<String> stillFiltered = new ArrayList<>();

        for (TransactionEntity tempTxn : userTemporaryTransactions) {
            AssetRequest assetRequest = tempTxn.getAssetRequest();
            if (assetRequest == null) {
                log.warn("Temporary transaction {} has no asset request, skipping", tempTxn.getId());
                failed.put(tempTxn.getId(), "No asset request stored");
                continue;
            }
            assetRequest.setAccountHolderId(tempTxn.getAccountHolderId());
            // Checked here as well as inside processing on purpose: here a still-blocked trade is left as it is ("Still
            // filtered"); inside, it is reported as "Re-filtered" — W-281 finding 3.
            if (temporaryTransactionService.filterOutTransaction(userMail, assetRequest, true)) {
                log.info("Transaction {} still blocked by corporate action, skipping", tempTxn.getId());
                stillFiltered.add(tempTxn.getId());
                continue;
            }

            try {
                log.info("Redriving transaction: {}", tempTxn.getId());
                redriveOne(userMail, tempTxn.getId(), assetRequest);
                succeeded.add(tempTxn.getId());
            } catch (IllegalArgumentException refused) {
                // A trade the rules refuse is this item's failure: its transaction rolled back, so neither a recorded trade
                // nor a lot is left for it. Anything else — the database, a collision — is not the item's: it
                // propagates and TradeCollisionRetry retries a collision (W-281 C2a).
                log.warn("Redrive of temporary transaction {} refused: {}", tempTxn.getId(), refused.getMessage());
                failed.put(tempTxn.getId(), refused.getMessage());
            }
        }

        // A redriven trade is never held back again since W-540d3c (its due actions are applied first), so none is re-filtered;
        // the route keeps the field until it goes with W-540m.
        List<String> filteredOut = List.of();
        String message = buildRedriveMessage(succeeded, failed, stillFiltered, filteredOut);
        return new RedriveResult(succeeded, failed, stillFiltered, filteredOut, message);
    }

    /**
     * One temporary through V2 in a transaction of its own: its trade is recorded and the temporary removed, or neither (W-470
     * C2). The recorded trade names the temporary ({@code sourceTempTransactionId}, unique), so a temporary kept beside it would
     * be a second copy.
     */
    private void redriveOne(UserMail userMail, String temporaryId, AssetRequest assetRequest) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assetRequest.setTempTransactionId(temporaryId);
            enter(userMail, assetRequest, IntakeRoute.REDRIVE, null);
            // A redriven trade has always answered PROCESSED (TransactionResponse.status); it keeps doing so on its own row
            transactionRepository.findByEmailAndSourceTempTransactionId(userMail.getEmail(), temporaryId)
                    .ifPresent(recorded -> recorded.setStatus(TransactionStatus.PROCESSED));
            temporaryTransactionService.removeTemporary(temporaryId);
        });
    }

    private static String buildRedriveMessage(List<String> succeeded, Map<String, String> failed, List<String> stillFiltered, List<String> filteredOut) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("Succeeded", succeeded.size());
        counts.put("Failed", failed.size());
        counts.put("Still filtered", stillFiltered.size());
        counts.put("Re-filtered", filteredOut.size());
        String outcomes = counts.entrySet().stream()
                .filter(count -> count.getValue() > 0)
                .map(count -> count.getKey() + ": " + count.getValue())
                .collect(Collectors.joining(", "));
        return outcomes.isEmpty() ? "No temporary transactions to redrive" : "Redrive complete. " + outcomes;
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

        String email = userMail.getEmail();
        String stockCode = assetRequest.getStockCode();
        BrokerName brokerName = assetRequest.getBrokerName();
        String accountHolderId = assetRequest.getAccountHolderId();
        LocalDate transactionDate = assetRequest.getTransactionDate();

        List<AssetEntity> stockEntities = portfolioRepository.findEligibleHoldingsForSell(email, stockCode, brokerName, accountHolderId,
                assetRequest.getSegment(), transactionDate);
        validateTransaction(stockEntities, assetRequest);
        allocateSaleV2(userMail, transactionId, stockEntities, assetRequest);

        List<String> updatedStockEntities = TCollectionUtil.applyMap(stockEntities, PortfolioService::hasNothingLeft, AssetEntity::getId);
        portfolioRepository.saveAll(stockEntities);

        if (!updatedStockEntities.isEmpty()) {
            portfolioRepository.deleteAllById(updatedStockEntities);
        }
    }

    /** The refusal names the segment, since lots of another segment held the same day do not count (W-385b). */
    private static void validateTransaction(List<AssetEntity> stockEntities, AssetRequest assetRequest) {
        double existingQuantity = TCollectionUtil.mapToDouble(stockEntities, AssetEntity::getQuantity).sum();

        double requested = assetRequest.getQuantity();
        if (stockEntities.isEmpty() || existingQuantity < requested && !DoubleUtil.equal(existingQuantity, requested)) {
            throw new IllegalArgumentException("Not enough " + assetRequest.getSegment() + " holdings of " + assetRequest.getStockCode()
                    + " to sell: " + wholeOrDecimal(existingQuantity) + " held, " + wholeOrDecimal(requested) + " sold");
        }
    }

    private static String wholeOrDecimal(double quantity) {
        return quantity == Math.rint(quantity) ? String.valueOf((long) quantity) : String.valueOf(quantity);
    }

    public void allocateSaleV2(UserMail userMail, String transactionId, List<AssetEntity> stockEntities, AssetRequest assetRequest) {

        List<TradeOutcomeRecorder.MatchedLot> matchedLots =
                SaleApportionment.match(stockEntities, assetRequest.getQuantity(), transactionId);
        List<BuyContext> buyContexts = TCollectionUtil.map(matchedLots, matched -> new BuyContext(matched.quantity(),
                matched.asset().getTransactionDate(), matched.asset().getPrice(), Optional.ofNullable(matched.asset().getAssetType())));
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

    private static ProfitLossContext toProfitLossContext(AssetRequest assetRequest, List<BuyContext> buyContexts, String transactionId) {


        double sellQuantity = assetRequest.getQuantity();
        LocalDate sellDate = assetRequest.getTransactionDate();
        double price = assetRequest.getPrice();
        String accountHolderId = assetRequest.getAccountHolderId();
        String stockCode = assetRequest.getStockCode();
        BrokerName brokerName = assetRequest.getBrokerName();

        return new ProfitLossContext(transactionId, sellQuantity, sellDate, price, stockCode, brokerName, assetRequest.getExchangeName(),
                assetRequest.getAssetType(), TransactionType.SELL, null, accountHolderId, buyContexts,
                assetRequest.getSegment());
    }

    public List<AssetEntity> stocksForCorporateActions(String email, String stockCode, LocalDate recordDate) {
        return portfolioRepository.findByEmailAndStockCodeAndTransactionDateBefore(email, stockCode, recordDate);
    }

    public void saveCorporateActionProcessedStocks(List<AssetEntity> stocks) {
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
