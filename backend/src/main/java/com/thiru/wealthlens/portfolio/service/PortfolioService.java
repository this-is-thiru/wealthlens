package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.context.TransactionRecord;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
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
import com.thiru.wealthlens.portfolio.service.intake.TradeValidity;
import com.thiru.wealthlens.portfolio.service.parser.AssetRequestParser;
import com.thiru.wealthlens.shared.dto.RedriveResult;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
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
    static final String HELD_FOR_CORPORATE_ACTION_MESSAGE =
            "Transaction stored as temporary transaction, needs to perform after corporate action ..!";

    static final String REPLAYED_MESSAGE =
            "Transaction already recorded; this submission was a repeat and changed nothing";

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
    private final TradeValidity tradeValidity;

    /** A trade entered by hand through V2: held for the owner's answer when it resembles an imported one (W-440e2). */
    @Transactional
    public String addTransactionV2(UserMail userMail, AssetRequest assetRequest, List<String> filteredOutTransactions) {
        return enter(userMail, assetRequest, IntakeRoute.BY_HAND, filteredOutTransactions);
    }

    /** A broker-import row through V2 (W-440c1): the import matched it against trades entered by hand already (W-440e1). */
    @Transactional
    public String addImportedTradeV2(UserMail userMail, AssetRequest assetRequest) {
        return enter(userMail, assetRequest, IntakeRoute.BROKER_IMPORT, new ArrayList<>());
    }

    /**
     * A held trade recorded through V2, whichever flow it records (W-440e1, W-440e2, W-416c): it leaves {@code held_trades} in the transaction
     * that records it, so a refusal keeps it held. Not through the routes, which refuse its stock while rows of it wait.
     */
    @Transactional
    public String recordHeldTrade(UserMail userMail, String heldTradeId, AssetRequest assetRequest) {
        heldTradeService.remove(heldTradeId);
        return enter(userMail, assetRequest, IntakeRoute.HELD_RELEASE, new ArrayList<>());
    }

    /**
     * Records a pending trade resolved via {@code /pending-trades} with explicit resolution audit metadata in the same
     * transaction, so any refusal rolls back and leaves the row {@code PENDING} (W-540b2).
     */
    @Transactional
    public String recordPendingTrade(UserMail userMail, String pendingTradeId, AssetRequest assetRequest,
                                     PendingTradeResolution resolution, String note, String correctionsJson) {
        heldTradeService.markRecorded(pendingTradeId, userMail.getEmail(), resolution, note, correctionsJson);
        return enter(userMail, assetRequest, IntakeRoute.HELD_RELEASE, new ArrayList<>());
    }

    /**
     * One trade through V2, the only flow since W-416c: the V2 route, every upload row, every redrive and every answered held
     * trade pass here, whichever flow a stored row names, and the intake's checks for its route decide whether it is recorded now
     * (W-540a).
     */
    private String enter(UserMail userMail, AssetRequest assetRequest, IntakeRoute route, List<String> filteredOutTransactions) {
        accountHolders.apply(userMail.getEmail(), assetRequest);
        return switch (tradeIntake.admit(new IncomingTrade(userMail, assetRequest, route))) {
            case IntakeVerdict.Held held -> held.answer();
            case IntakeVerdict.AwaitingCorporateAction awaiting -> {
                filteredOutTransactions.add(awaiting.temporaryId());
                yield HELD_FOR_CORPORATE_ACTION_MESSAGE;
            }
            case IntakeVerdict.Admitted admitted -> record(userMail, assetRequest);
        };
    }

    private String record(UserMail userMail, AssetRequest assetRequest) {
        TransactionType transactionType = assetRequest.getTransactionType();
        // Add transaction
        TransactionRecord record = transactionService.recordTransaction(userMail, assetRequest, TradeFlow.V2);
        if (record.replay()) {
            return REPLAYED_MESSAGE;
        }
        String transactionId = record.transactionId();

        return switch (transactionType) {
            case BUY -> {
                buyStockV2(userMail, transactionId, assetRequest);
                yield "Stock buy added to portfolio";
            }
            case SELL -> {
                sellStockV2(userMail, transactionId, assetRequest);
                yield "Stock sell updated in portfolio and profit and loss updated in profit and loss";
            }
        };
    }

    /**
     * Batch multi-row write: parses a spreadsheet and records each row through V2 — a lot per buy, a priced sale (W-416b,
     * D-1186 C2a) — atomically in one PostgreSQL transaction (W-337e, D-949).
     */
    @Transactional
    public String uploadTransactions(UserMail userMail, String quarter, MultipartFile file) {
        if (temporaryTransactionService.hasTemporaryTransactions(userMail)) {
            throw new BadRequestException("There are pending temporary transactions. Please redrive them before uploading transactions. Some transactions may be blocked due to pending corporate actions during upload.");
        }
        heldTradeService.requireNoneOpen(userMail, "uploading transactions");

        AssetRequestParser assetRequestParser = new AssetRequestParser(quarter);
        List<AssetRequest> assetRequests = assetRequestParser.parse(file);
        List<String> writtenHolders = namedHolders(userMail, assetRequests);

        List<String> filteredOutTransactions = new ArrayList<>();
        Map<String, Integer> equalRowsSoFar = new HashMap<>();
        Set<String> heldGroups = new HashSet<>();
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
            if (heldTradeService.isAnsweredSameTrade(userMail, assetRequest.getIdempotencyKey())) {
                repeated++;
            } else if (holdsUploadRow(userMail, assetRequest, new HeldTradeService.FileRow(file.getOriginalFilename(), row + 1, null),
                    heldGroups)) {
                held++;
            } else if (REPLAYED_MESSAGE.equals(uploadTrade(userMail, assetRequest, filteredOutTransactions, row + 1))) {
                repeated++;
            }
        }

        int recorded = assetRequests.size() - repeated - held - filteredOutTransactions.size();
        String answer = "From " + file.getOriginalFilename() + ", quarter " + quarter + ": " + recorded + " recorded, "
                + repeated + " already recorded by an earlier upload"
                + (held == 0 ? "" : ", " + held + " held for your answer at GET /api/v1/me/portfolio/held-trades");
        if (!filteredOutTransactions.isEmpty()) {
            answer += "; held back for a corporate action: " + filteredOutTransactions;
        }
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
     * An upload row held for the owner's answer instead of recorded (W-440e2): it resembles an imported trade, or a held row of its
     * stock, broker and holder came before it in this file — recording it would take a lot out of FIFO order.
     */
    private boolean holdsUploadRow(UserMail userMail, AssetRequest request, HeldTradeService.FileRow fileRow, Set<String> heldGroups) {
        String group = request.getStockCode() + "|" + request.getBrokerName() + "|" + request.getAccountHolderId();
        HeldTradeService.Origin origin = new HeldTradeService.Origin(HeldTradeSource.BY_HAND, TradeFlow.V2, fileRow);
        if (heldGroups.contains(group)) {
            heldTradeService.holdWaiting(userMail, request, origin);
            return true;
        }
        if (heldTradeService.isRecorded(userMail, request.getIdempotencyKey())) {
            return false;
        }
        Optional<TransactionEntity> imported = heldTradeService.resembledImport(userMail, request);
        if (imported.isEmpty()) {
            return false;
        }
        try {
            tradeValidity.validate(userMail, request);
        } catch (IllegalArgumentException refused) {
            throw new BadRequestException("Trade " + fileRow.row() + ": " + refused.getMessage());
        }
        heldTradeService.holdResembling(userMail, request, origin, imported.get());
        heldGroups.add(group);
        return true;
    }

    /**
     * One upload row through V2's processing (W-416b); a refusal names the trade, numbered by its place among the sheet's
     * trades — the upload does not know the sheet's row (W-277 C2a).
     */
    private String uploadTrade(UserMail userMail, AssetRequest assetRequest, List<String> filteredOutTransactions, int trade) {
        try {
            return enter(userMail, assetRequest, IntakeRoute.UPLOAD, filteredOutTransactions);
        } catch (IllegalArgumentException refused) {
            throw new BadRequestException("Trade " + trade + ": " + refused.getMessage());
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
        List<String> filteredOut = new ArrayList<>();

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
                if (redriveOne(userMail, tempTxn.getId(), assetRequest)) {
                    succeeded.add(tempTxn.getId());
                } else {
                    filteredOut.add(tempTxn.getId());
                }
            } catch (IllegalArgumentException refused) {
                // A trade the rules refuse is this item's failure: its transaction rolled back, so neither a recorded trade
                // nor a lot is left for it. Anything else — the database, a collision — is not the item's: it
                // propagates and TradeCollisionRetry retries a collision (W-281 C2a).
                log.warn("Redrive of temporary transaction {} refused: {}", tempTxn.getId(), refused.getMessage());
                failed.put(tempTxn.getId(), refused.getMessage());
            }
        }

        String message = buildRedriveMessage(succeeded, failed, stillFiltered, filteredOut);
        return new RedriveResult(succeeded, failed, stillFiltered, filteredOut, message);
    }

    /**
     * One temporary through V2 in a transaction of its own: true when its trade was recorded and the temporary removed,
     * false when a corporate action blocks it again, the temporary then left as it is (W-470 C2). The recorded trade names
     * the temporary ({@code sourceTempTransactionId}, unique), so a temporary kept beside it would be a second copy.
     */
    private boolean redriveOne(UserMail userMail, String temporaryId, AssetRequest assetRequest) {
        return Boolean.TRUE.equals(new TransactionTemplate(transactionManager).execute(status -> {
            List<String> blockedAgain = new ArrayList<>();
            assetRequest.setTempTransactionId(temporaryId);
            enter(userMail, assetRequest, IntakeRoute.REDRIVE, blockedAgain);
            if (!blockedAgain.isEmpty()) {
                return false;
            }
            // A redriven trade has always answered PROCESSED (TransactionResponse.status); it keeps doing so on its own row
            transactionRepository.findByEmailAndSourceTempTransactionId(userMail.getEmail(), temporaryId)
                    .ifPresent(recorded -> recorded.setStatus(TransactionStatus.PROCESSED));
            temporaryTransactionService.removeTemporary(temporaryId);
            return true;
        }));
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

        double sellQuantity = assetRequest.getQuantity();
        Iterator<AssetEntity> stockEntitiesIterator = stockEntities.iterator();
        List<BuyContext> buyContexts = new ArrayList<>();
        List<TradeOutcomeRecorder.MatchedLot> matchedLots = new ArrayList<>();
        while (isLeftToSell(sellQuantity)) {
            AssetEntity assetEntity = stockEntitiesIterator.next();
            assetEntity.getSellTransactionIds().add(transactionId);
            Double assetQuantity = assetEntity.getQuantity();

            if (takesWholeLot(sellQuantity, assetQuantity)) {
                buyContexts.add(new BuyContext(assetEntity.getQuantity(), assetEntity.getTransactionDate(), assetEntity.getPrice(),
                        Optional.ofNullable(assetEntity.getAssetType())));
                matchedLots.add(new TradeOutcomeRecorder.MatchedLot(assetEntity, assetQuantity, assetQuantity));

                assetEntity.setQuantity(0D);
                sellQuantity = sellQuantity - assetQuantity;
            } else {
                buyContexts.add(new BuyContext(sellQuantity, assetEntity.getTransactionDate(), assetEntity.getPrice(),
                        Optional.ofNullable(assetEntity.getAssetType())));
                matchedLots.add(new TradeOutcomeRecorder.MatchedLot(assetEntity, sellQuantity, assetQuantity));

                double remainingQuantity = assetQuantity - sellQuantity;
                assetEntity.setQuantity(remainingQuantity);
                sellQuantity = 0;
            }
        }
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
