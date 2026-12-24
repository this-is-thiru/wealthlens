package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.BrokerCredit;
import com.thiru.wealthlens.portfolio.dto.BrokerImportPeriod;
import com.thiru.wealthlens.portfolio.dto.BrokerImportPeriod.Resolved;
import com.thiru.wealthlens.portfolio.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.service.intake.InsideTenderWindow;
import com.thiru.wealthlens.portfolio.service.intake.SameDaySetOff;
import com.thiru.wealthlens.portfolio.service.intake.TenderPairOrder;
import com.thiru.wealthlens.portfolio.service.parser.BrokerTradebookRegistry;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.service.rebuild.LateRebuildRefusedException;
import com.thiru.wealthlens.portfolio.service.rebuild.LateTradeRebuilds;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Imports a broker's tradebook through V2 (W-440c1 – W-440c4; D-1057 – D-1061): Zerodha's, Upstox's equity and fund statements, and
 * Fyers'. Every row is checked before any is recorded, and one failing
 * check refuses the file (C3a): its layout and cells, its start (C8a), and its instruments in the registry (W-440b). A row before a corporate
 * action already performed rebuilds its holding, or is refused, as on every route (W-540d3c, replacing C13a's file check). Each row then goes through V2 with W-440a's key, so a file sent again, or one
 * overlapping it, records no trade twice; the file contributes its coverage period (W-586e e1), trade keys (C5a) and rows held for the owner's answer
 * (W-440e1, D-1063 C16): one resembling a trade entered by hand, and every later row of its stock.
 *
 * <p>A Zerodha IPO row, and an Upstox allotment (W-540q8), is an IPO credit (W-540l2): its stated depository credit date arrives beside the file, it is recorded through
 * {@link SecurityMovementService#record} before the file's trades so a sale in the same file finds its shares, and a repeat is found
 * from the holder's live IPO credits rather than a key. A Zerodha buyback row waits for the owner's answer like any sale inside a
 * stored buyback's window, and is refused when none is stored (W-540q8).
 *
 * <p>Rows of a holding family record in one transaction, retried as a group on a collision. A refusal rolls back that family
 * and leaves the other families free to record.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class BrokerTradebookImport {

    private static final double PRICE_ROUNDING_SLACK = 1e-9;

    /** A safe upper bound for the database's date column when every trade of a stock is asked for. */
    private static final LocalDate LAST_TRADE_DATE = LocalDate.of(9999, 12, 31);

    private final TradeCollisionRetry tradeCollisionRetry;
    private final BrokerImportStartService brokerImportStartService;
    private final InstrumentAliasService instrumentAliasService;
    private final HeldTradeService heldTradeService;
    private final StockRenameService stockRenameService;
    private final AccountHolders accountHolders;
    private final BrokerTradebookRegistry brokerTradebookRegistry;
    private final PortfolioService portfolioService;
    private final SecurityMovementService securityMovementService;
    private final SecurityMovementRepository securityMovementRepository;
    private final TransactionRepository transactionRepository;
    private final HoldingKeyLock holdingKeyLock;
    private final PlatformTransactionManager transactionManager;
    private final TenderPairOrder tenderPairOrder;
    private final SameDaySetOff sameDaySetOff;
    private final ImportFileReads importFileReads;
    private final HoldingRebuildDryRun holdingRebuildDryRun;
    private final CoveredPeriods coveredPeriods;
    private final PendingTradeRelease pendingTradeRelease;
    private final OpeningSuggestions openingSuggestions;

    private record ImportedFile(String holderId, String summary, Set<String> heldKeys) {
    }

    /**
     * @param exchangeName the exchange of every trade in a Fyers file, which names none (D-1060 C7b); refused for a broker whose file
     *                     names its own
     * @param ipoCreditDates each IPO row's depository credit date, repeated as {@code SYMBOL:yyyy-MM-dd} (W-540l2); an Upstox row's
     *                       is named by its scrip code (W-540q8)
     */
    public String importTrades(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId,
                               Optional<String> exchangeName, List<String> ipoCreditDates, MultipartFile file, BrokerImportPeriod period) {
        ImportedFile imported = importFileReads.during(() ->
                importFile(userMail, brokerName, accountHolderId, exchangeName, ipoCreditDates, file, period));
        int recorded = pendingTradeRelease.checkOpeningsAfterImport(userMail, brokerName, imported.holderId());
        int suggestible = openingSuggestions.countSuggestibleHeldSales(
                userMail.getEmail(), brokerName, imported.holderId(), imported.heldKeys());
        String summary = imported.summary();
        if (suggestible > 0) {
            summary += "\n" + suggestible + " held: no holding before them; see GET /api/v1/me/portfolio/opening-suggestions";
        }
        return recorded == 0 ? summary : summary + "\nOpening backfill: " + recorded + " recorded";
    }

    private ImportedFile importFile(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId,
                              Optional<String> exchangeName, List<String> ipoCreditDates, MultipartFile file, BrokerImportPeriod period) {
        AccountHolderEntity holder = accountHolders.resolve(userMail.getEmail(), accountHolderId);
        BrokerTradebook tradebook = read(file, brokerName, exchangeName, period.isStated());
        Optional<Resolved> coverage = period.resolve(tradebook);
        LocalDate start = brokerImportStartService.requireStart(userMail, brokerName, holder.getId());
        Map<String, LocalDate> creditDates = parseCreditDates(ipoCreditDates);
        List<CreditRequest> credits = creditRequests(brokerName, holder, tradebook.credits(), creditDates);
        List<AssetRequest> requests = new ArrayList<>();
        List<InstrumentAliasKind> unresolvedKinds = new ArrayList<>();
        Map<Instrument, Optional<String>> stockCodes = new HashMap<>();
        Set<String> currentCodes = new LinkedHashSet<>();
        for (BrokerTrade trade : tradebook.trades()) {
            BrokerName aliasBroker = trade.instrumentKind().isBrokersOwn() ? brokerName : null;
            Instrument instrument = new Instrument(trade.instrumentKind(), aliasBroker, trade.instrument());
            Optional<String> resolved = stockCodes.computeIfAbsent(instrument, alias ->
                    instrumentAliasService.stockCodeOf(alias.kind(), alias.broker(), alias.value()));
            if (trade.settlement() == TradeSettlement.BUYBACK) {
                requireStoredBuyback(trade, resolved);
            }
            if (resolved.isPresent()) {
                String stockCode = resolved.get();
                if (currentCodes.add(stockCode)) {
                    requireCurrentCode(trade.row(), stockCode);
                }
                requests.add(asRequest(trade, stockCode, brokerName, holder));
                unresolvedKinds.add(null);
            } else {
                requests.add(asRequest(trade, trade.instrument(), brokerName, holder));
                unresolvedKinds.add(trade.instrumentKind());
            }
        }
        Optional<LocalDate> earlier = coverage.map(resolved -> resolved.range().coversFrom()).filter(date -> date.isBefore(start));
        if (earlier.isPresent()) {
            brokerImportStartService.requireNoHandEntry(userMail, brokerName, holder.getId(), start);
        }
        FileStart fileStart = new FileStart(userMail, brokerName, holder.getId(), earlier);
        CreditOutcome creditOutcome = recordCredits(userMail, brokerName, holder, credits, fileStart);
        String fileName = file.getOriginalFilename();
        Runnable recordCoverage = () -> coverage.ifPresent(resolved -> coveredPeriods.record(userMail.getEmail(),
                brokerName, holder.getId(), Objects.toString(fileName, ""), resolved));
        RecordSummary recorded = record(userMail, fileName, tradebook.trades(), requests, unresolvedKinds, creditOutcome,
                new FileWrites(fileStart, recordCoverage));
        return new ImportedFile(holder.getId(), fileStart.appendTo(recorded.summary()), recorded.heldKeys());
    }

    private BrokerTradebook read(MultipartFile file, BrokerName brokerName, Optional<String> exchangeName, boolean allowEmpty) {
        try (InputStream in = file.getInputStream()) {
            return brokerTradebookRegistry.read(brokerName, exchangeName, in, allowEmpty);
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }

    private static Map<String, LocalDate> parseCreditDates(List<String> values) {
        Map<String, LocalDate> dates = new LinkedHashMap<>();
        for (String value : values) {
            String text = value == null ? "" : value.strip();
            int colon = text.indexOf(':');
            if (colon <= 0 || colon == text.length() - 1) {
                throw new BadRequestException("ipoCreditDate \"" + value + "\" is not SYMBOL:yyyy-MM-dd");
            }
            String symbol = text.substring(0, colon);
            LocalDate date;
            try {
                date = LocalDate.parse(text.substring(colon + 1));
            } catch (DateTimeParseException notADate) {
                throw new BadRequestException("ipoCreditDate \"" + value + "\" has no yyyy-MM-dd date");
            }
            LocalDate earlier = dates.put(symbol, date);
            if (earlier != null && !earlier.equals(date)) {
                throw new BadRequestException("ipoCreditDate names " + symbol + " twice with different dates");
            }
        }
        return dates;
    }

    private List<CreditRequest> creditRequests(BrokerName brokerName, AccountHolderEntity holder, List<BrokerCredit> credits,
                                               Map<String, LocalDate> creditDates) {
        if (credits.isEmpty()) {
            if (!creditDates.isEmpty()) {
                throw new BadRequestException("ipoCreditDate names \"" + creditDates.keySet().iterator().next()
                        + "\", but the file has no IPO row");
            }
            return List.of();
        }
        Set<String> creditSymbols = new LinkedHashSet<>();
        for (BrokerCredit credit : credits) {
            creditSymbols.add(credit.instrument());
        }
        for (String symbol : creditDates.keySet()) {
            if (!creditSymbols.contains(symbol)) {
                throw new BadRequestException("ipoCreditDate names \"" + symbol + "\", which no IPO row in the file has");
            }
        }
        List<CreditRequest> requests = new ArrayList<>();
        for (BrokerCredit credit : credits) {
            LocalDate creditDate = creditDates.get(credit.instrument());
            if (creditDate == null) {
                throw new BadRequestException("Row " + credit.row() + ", \"" + credit.instrument()
                        + "\": no IPO credit date for the file's date " + credit.statementDate()
                        + "; send ipoCreditDate=" + credit.instrument() + ":yyyy-MM-dd");
            }
            String stockCode = resolveCreditStockCode(credit, brokerName);
            requireCurrentCode(credit.row(), stockCode);
            String isin = creditIsin(credit.row(), stockCode, creditDate);
            SecurityMovementRequest request = new SecurityMovementRequest(holder.getId(), brokerName, credit.assetType(),
                    stockCode, credit.symbol(), isin, MovementDirection.CREDIT, credit.reasonCode(), credit.quantity(),
                    creditDate, credit.unitPrice(), null, 0.0,
                    "Dated " + credit.statementDate() + " in the broker's tradebook", null, null, null,
                    null, null, null, null, null, null);
            requests.add(new CreditRequest(credit, stockCode, request));
        }
        return requests;
    }

    private String resolveCreditStockCode(BrokerCredit credit, BrokerName brokerName) {
        BrokerName aliasBroker = credit.instrumentKind().isBrokersOwn() ? brokerName : null;
        return instrumentAliasService.stockCodeOf(credit.instrumentKind(), aliasBroker, credit.instrument())
                .orElseThrow(() -> new BadRequestException("Row " + credit.row() + ": " + credit.instrumentKind() + " \""
                        + credit.instrument() + "\" is not registered; register it at"
                        + " /api/v1/admin/portfolio/instrument-aliases"));
    }

    /** A buyback row becomes the owner's to answer only inside a stored buyback; without one it would be recorded as a market sale. */
    private void requireStoredBuyback(BrokerTrade trade, Optional<String> stockCode) {
        String code = stockCode.orElseThrow(() -> new BadRequestException("Row " + trade.row() + ": " + trade.instrumentKind() + " \""
                + trade.instrument() + "\" is not registered; register it at /api/v1/admin/portfolio/instrument-aliases"));
        boolean stored = importFileReads.actions(code, CorporateActionType.TENDER_ACTIONS).stream()
                .anyMatch(action -> InsideTenderWindow.windowCovers(action, trade.tradeDate()));
        if (!stored) {
            throw new BadRequestException("Row " + trade.row() + ": a buyback of " + code + " on " + trade.tradeDate()
                    + ", but no stored buyback's window covers that date; record the company's buyback first, then send the file again");
        }
    }

    private String creditIsin(int row, String stockCode, LocalDate creditDate) {
        try {
            return instrumentAliasService.tradedIsin(stockCode, creditDate, Optional.empty());
        } catch (BadRequestException refused) {
            throw new BadRequestException("Row " + row + ": " + refused.getMessage());
        }
    }

    /** A retired code is refused before any row is recorded, as the file's other checks are (W-356b Q3a). */
    private void requireCurrentCode(int row, String stockCode) {
        try {
            stockRenameService.requireCurrentCode(stockCode);
        } catch (IllegalArgumentException retired) {
            throw new BadRequestException("Row " + row + ": " + retired.getMessage());
        }
    }

    private static AssetRequest asRequest(BrokerTrade trade, String stockCode, BrokerName brokerName, AccountHolderEntity holder) {
        AssetRequest request = new AssetRequest();
        request.setStockCode(stockCode);
        request.setStockName(trade.name());
        if (trade.instrumentKind() == InstrumentAliasKind.ISIN) {
            request.setIsin(trade.instrument());
        }
        request.setExchangeName(trade.exchange());
        request.setBrokerName(brokerName);
        request.setAccountHolderId(holder.getId());
        request.setAccountHolder(holder.getName());
        request.setAssetType(trade.assetType());
        request.setTransactionType(trade.side());
        request.setQuantity(trade.quantity());
        request.setPrice(trade.price());
        request.setTransactionDate(trade.tradeDate());
        request.setOrderId(trade.orderId());
        request.setOrderExecutionDateTime(trade.executedAt());
        request.setTradeNature(trade.tradeNature());
        request.setProduct(trade.product());
        return request;
    }

    private CreditOutcome recordCredits(UserMail userMail, BrokerName brokerName, AccountHolderEntity holder,
                                        List<CreditRequest> credits, FileStart fileStart) {
        if (credits.isEmpty()) {
            return CreditOutcome.NONE;
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        WriteAttempt<CreditOutcome> attempt = tradeCollisionRetry.attempt(() -> template.execute(status -> {
            Optional<String> move = fileStart.move();
            CreditOutcome result = recordCreditsUnderLock(userMail, brokerName, holder, credits);
            if (result.recorded() == 0 && move.isPresent()) {
                status.setRollbackOnly();
            }
            return new WriteAttempt<>(result, move);
        }));
        CreditOutcome outcome = Objects.requireNonNull(attempt).result();
        if (outcome.recorded() > 0) {
            fileStart.committed(attempt.move());
        }
        return outcome;
    }

    private CreditOutcome recordCreditsUnderLock(UserMail userMail, BrokerName brokerName, AccountHolderEntity holder,
                                                 List<CreditRequest> credits) {
        String email = userMail.getEmail();
        List<HoldingKey> keys = credits.stream()
                .map(credit -> new HoldingKey(email, credit.stockCode(), brokerName, holder.getId()))
                .distinct().sorted(HoldingKey.READING_ORDER).toList();
        keys.forEach(holdingKeyLock::holdFor);
        Map<String, List<SecurityMovementEntity>> storedByStock = new LinkedHashMap<>();
        for (CreditRequest credit : credits) {
            storedByStock.computeIfAbsent(credit.stockCode(), stockCode ->
                    securityMovementRepository.findByEmailAndAccountHolderIdAndStockCodeAndReasonCodeAndVoidedFalse(
                            email, holder.getId(), stockCode, MovementReasonCode.IPO_CREDIT));
        }
        refuseUnmatchedAndHandEnteredBuy(email, holder, brokerName, credits, storedByStock);
        int recorded = 0;
        int repeated = 0;
        Map<CreditKey, Integer> occurrences = new HashMap<>();
        for (CreditRequest credit : credits) {
            CreditKey key = new CreditKey(credit.stockCode(), credit.credit().quantity(), credit.credit().unitPrice());
            int occurrence = occurrences.merge(key, 1, Integer::sum);
            long already = storedByStock.get(credit.stockCode()).stream()
                    .filter(stored -> sameCredit(stored, credit, brokerName)).count();
            if (already >= occurrence) {
                repeated++;
                continue;
            }
            try {
                securityMovementService.record(userMail, credit.request());
            } catch (BadRequestException refused) {
                throw new BadRequestException("Row " + credit.credit().row() + ": " + refused.getMessage());
            }
            recorded++;
        }
        return new CreditOutcome(recorded, repeated);
    }

    private void refuseUnmatchedAndHandEnteredBuy(String email, AccountHolderEntity holder, BrokerName brokerName,
                                                  List<CreditRequest> credits,
                                                  Map<String, List<SecurityMovementEntity>> storedByStock) {
        for (CreditRequest credit : credits) {
            List<CreditRequest> fileRows = credits.stream()
                    .filter(row -> row.stockCode().equals(credit.stockCode())).toList();
            for (SecurityMovementEntity stored : storedByStock.get(credit.stockCode())) {
                if (fileRows.stream().noneMatch(row -> sameCredit(stored, row, brokerName))) {
                    throw new BadRequestException("Row " + credit.credit().row() + ": the holder already has an IPO credit of "
                            + credit.stockCode() + " with id " + stored.getId() + " that no row of this file matches");
                }
            }
            Optional<TransactionEntity> buy = handEnteredBuy(email, holder.getId(), brokerName, credit);
            if (buy.isPresent()) {
                throw new BadRequestException("Row " + credit.credit().row() + ": the holder already has a BUY of "
                        + credit.stockCode() + " with id " + buy.get().getId() + " at " + buy.get().getPrice() + ", within "
                        + HeldTradeService.SAME_TRADE_PRICE_MARGIN_RUPEES
                        + " of this IPO's price; an IPO entered by hand as a trade is not imported again");
            }
        }
    }

    private Optional<TransactionEntity> handEnteredBuy(String email, String holderId, BrokerName brokerName,
                                                       CreditRequest credit) {
        return transactionRepository.findByEmailAndStockCodeAndTransactionDateBefore(email, credit.stockCode(), LAST_TRADE_DATE)
                .stream()
                .filter(trade -> Objects.equals(trade.getAccountHolderId(), holderId))
                .filter(trade -> trade.getBrokerName() == brokerName)
                .filter(trade -> trade.getTransactionType() == TransactionType.BUY)
                .filter(trade -> trade.getCorporateActionType() == null)
                .filter(trade -> !HeldTradeService.isImported(trade))
                .filter(trade -> trade.getVoidedAt() == null)
                .filter(trade -> trade.getStatus() == null || trade.getStatus() == TransactionStatus.PROCESSED)
                .filter(trade -> trade.getQuantity() != null && DoubleUtil.equal(trade.getQuantity(), credit.credit().quantity()))
                .filter(trade -> Math.abs(trade.getPrice() - credit.credit().unitPrice())
                        <= HeldTradeService.SAME_TRADE_PRICE_MARGIN_RUPEES + PRICE_ROUNDING_SLACK)
                .findFirst();
    }

    private static boolean sameCredit(SecurityMovementEntity stored, CreditRequest credit, BrokerName brokerName) {
        return stored.getDirection() == MovementDirection.CREDIT
                && stored.getReasonCode() == MovementReasonCode.IPO_CREDIT
                && Objects.equals(stored.getAccountHolderId(), credit.request().accountHolderId())
                && stored.getBrokerName() == brokerName
                && Objects.equals(stored.getStockCode(), credit.stockCode())
                && DoubleUtil.equal(stored.getQuantity(), credit.credit().quantity())
                && statedUnitCost(stored).filter(cost -> DoubleUtil.equal(cost, credit.credit().unitPrice())).isPresent();
    }

    /** A credit entered by hand may state its total cost instead of its unit cost. */
    private static Optional<Double> statedUnitCost(SecurityMovementEntity stored) {
        if (stored.getUnitCost() != null) {
            return Optional.of(stored.getUnitCost());
        }
        return Optional.ofNullable(stored.getTotalCost()).map(total -> total / stored.getQuantity());
    }

    /**
     * Each a V2 trade keyed as W-440a keys an upload row, under its own prefix so a row entered by hand is told from an imported
     * one (W-440e1): a row resembling one entered by hand is held, and every later row of its stock waits behind it. Rows run in
     * execution order, with a buyback window's sale ahead of its equal opposite buy from the same file (W-583).
     */
    private RecordSummary record(UserMail userMail, String fileName, List<BrokerTrade> trades, List<AssetRequest> requests,
                                 List<InstrumentAliasKind> unresolvedKinds, CreditOutcome creditOutcome, FileWrites writes) {
        List<Integer> order = tenderPairOrder.order(requests);
        Set<String> settled = assignTradeKeys(userMail, requests, order);
        SameDaySetOff.Outcome setOff = sameDaySetOff.of(userMail, requests, order, settled, neverNetted(trades));
        Map<RowOutcome, Integer> outcomes = new EnumMap<>(RowOutcome.class);
        Set<String> heldKeys = new HashSet<>();
        List<String> refusals = new ArrayList<>();
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        Map<List<HoldingKey>, List<ImportedRow>> groups = groupRows(userMail, fileName, trades, unresolvedKinds, setOff.parts());
        boolean coverageCommitted = false;
        for (var group : groups.entrySet()) {
            boolean recordPeriod = !coverageCommitted;
            try {
                WriteAttempt<RecordedGroup> attempt = writeGroup(userMail, group, settled, writes, recordPeriod, template);
                RecordedGroup committed = Objects.requireNonNull(attempt).result();
                if (committed.hasNewRows()) {
                    writes.start().committed(attempt.move());
                }
                committed.outcomes().forEach((outcome, count) -> outcomes.merge(outcome, count, Integer::sum));
                settled.addAll(committed.settled());
                heldKeys.addAll(committed.heldKeys());
                coverageCommitted |= committed.hasNewRows();
            } catch (BadRequestException refused) {
                refusals.add(refused.getMessage());
            }
        }
        if (!refusals.isEmpty() && outcomes.getOrDefault(RowOutcome.RECORDED, 0) == 0
                && outcomes.getOrDefault(RowOutcome.HELD, 0) == 0 && creditOutcome.recorded() == 0) {
            throw new BadRequestException(String.join("\n", refusals));
        }
        if (!coverageCommitted) {
            Optional<String> move = tradeCollisionRetry.attempt(() -> template.execute(status -> {
                Optional<String> changed = writes.start().move();
                writes.coverage().run();
                return changed;
            }));
            writes.start().committed(Objects.requireNonNull(move));
        }
        List<String> lines = new ArrayList<>(List.of(summarize(fileName, trades.isEmpty(), creditOutcome, outcomes)));
        lines.addAll(setOff.notes());
        trades.stream().filter(trade -> trade.settlement() == TradeSettlement.BUYBACK)
                .forEach(trade -> lines.add("Row " + trade.row() + ": the file names no exchange for this buyback; "
                        + trade.exchange() + " is recorded"));
        lines.addAll(refusals);
        return new RecordSummary(String.join("\n", lines), heldKeys);
    }

    private static Set<Integer> neverNetted(List<BrokerTrade> trades) {
        return IntStream.range(0, trades.size()).filter(index -> trades.get(index).settlement() != TradeSettlement.NETTED)
                .boxed().collect(Collectors.toSet());
    }

    private record RecordSummary(String summary, Set<String> heldKeys) {
    }

    private WriteAttempt<RecordedGroup> writeGroup(UserMail userMail, Map.Entry<List<HoldingKey>, List<ImportedRow>> group,
            Set<String> settled, FileWrites writes, boolean recordPeriod, TransactionTemplate template) {
        Map<HoldingKey, RefusedLateKey> refusedLateKeys = new HashMap<>();
        while (true) {
            try {
                return tradeCollisionRetry.attempt(() -> template.execute(status -> {
                    Optional<String> move = writes.start().move();
                    if (recordPeriod) {
                        writes.coverage().run();
                    }
                    RecordedGroup result = recordGroup(userMail, group.getKey(), group.getValue(), settled, refusedLateKeys);
                    if (recordPeriod && !result.hasNewRows()) {
                        // A repeat alone cannot justify storing coverage if all other groups are refused.
                        status.setRollbackOnly();
                    }
                    return new WriteAttempt<>(result, move);
                }));
            } catch (LateRebuildRefusedException refused) {
                RefusedLateKey added = new RefusedLateKey(refused.earliestLateDate(), refused.reason());
                if (refusedLateKeys.putIfAbsent(refused.key(), added) != null) {
                    throw refused;
                }
            }
        }
    }

    private record RefusedLateKey(LocalDate earliestDate, String reason) {
    }

    private record FileWrites(FileStart start, Runnable coverage) {
    }

    private record WriteAttempt<T>(T result, Optional<String> move) {
    }

    @RequiredArgsConstructor
    private final class FileStart {

        private final UserMail user;
        private final BrokerName broker;
        private final String holder;
        private final Optional<LocalDate> earlier;

        private boolean committed;
        private Optional<String> message = Optional.empty();

        private Optional<String> move() {
            return committed ? Optional.empty()
                    : earlier.flatMap(date -> brokerImportStartService.moveEarlier(user, broker, holder, date));
        }

        private void committed(Optional<String> move) {
            if (!committed) {
                message = move;
                committed = true;
            }
        }

        private String appendTo(String summary) {
            return message.map(move -> summary + "\n" + move).orElse(summary);
        }
    }

    private static String summarize(String fileName, boolean withoutTrades, CreditOutcome creditOutcome, Map<RowOutcome, Integer> outcomes) {
        int held = outcomes.getOrDefault(RowOutcome.HELD, 0);
        log.info("Broker import: {}; IPO credits: {} recorded, {} already recorded", outcomes, creditOutcome.recorded(),
                creditOutcome.repeated());
        String tradeSummary = outcomes.getOrDefault(RowOutcome.RECORDED, 0) + " recorded, "
                + outcomes.getOrDefault(RowOutcome.REPEATED, 0) + " already recorded by an earlier import or upload"
                + (held == 0 ? "" : ", " + held + " held for your answer at GET /api/v1/me/portfolio/pending-trades");
        if (creditOutcome.recorded() + creditOutcome.repeated() == 0) {
            return "From " + fileName + ": " + tradeSummary;
        }
        String creditSummary = creditOutcome.recorded()
                + (creditOutcome.recorded() == 1 ? " IPO credit recorded, " : " IPO credits recorded, ")
                + creditOutcome.repeated() + " already recorded";
        return "From " + fileName + ": " + creditSummary
                + (withoutTrades ? "" : "; " + tradeSummary);
    }

    private Map<List<HoldingKey>, List<ImportedRow>> groupRows(UserMail userMail, String fileName, List<BrokerTrade> trades,
                                                               List<InstrumentAliasKind> unresolvedKinds,
                                                               List<SameDaySetOff.Part> parts) {
        String email = userMail.getEmail();
        Map<HoldingKey, LocalDate> lastDates = new LinkedHashMap<>();
        for (SameDaySetOff.Part part : parts) {
            AssetRequest request = part.request();
            lastDates.merge(keyOf(email, request), request.getTransactionDate(),
                    (first, second) -> first.isAfter(second) ? first : second);
        }
        Map<HoldingKey, List<HoldingKey>> families = holdingRebuildDryRun.importFamilies(email, lastDates);
        Map<List<HoldingKey>, List<ImportedRow>> groups = new LinkedHashMap<>();
        for (SameDaySetOff.Part part : parts) {
            AssetRequest request = part.request();
            List<HoldingKey> family = families.get(keyOf(email, request));
            groups.computeIfAbsent(family, ignored -> new ArrayList<>())
                    .add(new ImportedRow(fileName, trades.get(part.index()), request, unresolvedKinds.get(part.index())));
        }
        return groups;
    }

    private static HoldingKey keyOf(String email, AssetRequest request) {
        return new HoldingKey(email, request.getStockCode(), request.getBrokerName(), request.getAccountHolderId());
    }

    private RecordedGroup recordGroup(UserMail userMail, List<HoldingKey> keys, List<ImportedRow> rows, Set<String> fileSettled,
                                      Map<HoldingKey, RefusedLateKey> refusedLateKeys) {
        Set<String> settled = new HashSet<>();
        return importFileReads.duringGroup(settled, () -> {
            keys.forEach(holdingKeyLock::holdFor);
            List<String> candidates = rows.stream().map(row -> row.request().getIdempotencyKey()).distinct().toList();
            candidates.stream().filter(fileSettled::contains).forEach(settled::add);
            // Another import may have committed keys while this group was waiting for its locks.
            settled.addAll(heldTradeService.settledAmong(userMail, candidates.stream().filter(key -> !settled.contains(key)).toList()));
            readGroupIntake(userMail, rows, settled);
            Set<String> groupHeldKeys = new HashSet<>();
            return new RecordedGroup(recordRows(userMail, rows, refusedLateKeys, groupHeldKeys), settled, groupHeldKeys);
        });
    }

    private void readGroupIntake(UserMail userMail, List<ImportedRow> rows, Set<String> settled) {
        Map<HoldingKey, Set<LocalDate>> dates = new LinkedHashMap<>();
        for (ImportedRow row : rows) {
            AssetRequest request = row.request();
            if (!settled.contains(request.getIdempotencyKey())) {
                dates.computeIfAbsent(keyOf(userMail.getEmail(), request), ignored -> new HashSet<>()).add(request.getTransactionDate());
            }
        }
        dates.forEach(heldTradeService::readImportIntake);
    }

    private Map<RowOutcome, Integer> recordRows(UserMail userMail, List<ImportedRow> rows,
                                                Map<HoldingKey, RefusedLateKey> refusedLateKeys, Set<String> groupHeldKeys) {
        Map<RowOutcome, Integer> outcomes = new EnumMap<>(RowOutcome.class);
        LateTradeRebuilds lateRebuilds = new LateTradeRebuilds();
        Set<HoldingKey> heldRefused = new HashSet<>();
        for (ImportedRow row : rows) {
            try {
                RowOutcome outcome = recordRow(userMail, row, lateRebuilds, refusedLateKeys, heldRefused);
                if (outcome == RowOutcome.HELD && row.request().getIdempotencyKey() != null) {
                    groupHeldKeys.add(row.request().getIdempotencyKey());
                }
                outcomes.merge(outcome, 1, Integer::sum);
            } catch (IllegalArgumentException refused) {
                throw new BadRequestException(row.request().getStockCode() + ": row " + row.trade().row() + ": " + refused.getMessage()
                        + "; its " + rows.size() + " rows in this file were not recorded — fix the row and send the file again,"
                        + " rows already recorded are not recorded twice");
            }
        }
        portfolioService.rebuildLateKeys(userMail, lateRebuilds, true);
        return outcomes;
    }

    private Set<String> assignTradeKeys(UserMail userMail, List<AssetRequest> requests, List<Integer> order) {
        Map<String, Integer> equalRowsSoFar = new HashMap<>();
        List<List<String>> rowKeys = new ArrayList<>();
        Set<String> candidates = new LinkedHashSet<>();
        for (int index : order) {
            AssetRequest request = requests.get(index);
            String trade = TradeFingerprint.ofRow(userMail.getEmail(), request, request.getAccountHolderId());
            int occurrence = equalRowsSoFar.merge(trade, 1, Integer::sum);
            List<String> keys = new ArrayList<>();
            keys.add(HeldTradeService.IMPORT_KEY_PREFIX + trade + ":" + occurrence);
            // Rows recorded before W-505b used the holder's name and account type.
            TradeFingerprint.ofRowBeforeW505b(userMail.getEmail(), request, request.getAccountHolder()).stream()
                    .map(earlier -> HeldTradeService.IMPORT_KEY_PREFIX + earlier + ":" + occurrence)
                    .forEach(keys::add);
            candidates.addAll(keys);
            rowKeys.add(keys);
        }
        Set<String> settled = heldTradeService.settledAmong(userMail, candidates);
        for (int position = 0; position < order.size(); position++) {
            List<String> keys = rowKeys.get(position);
            requests.get(order.get(position)).setIdempotencyKey(keys.stream().filter(settled::contains).findFirst().orElse(keys.getFirst()));
        }
        return settled;
    }

    private record Instrument(InstrumentAliasKind kind, BrokerName broker, String value) {
    }

    private enum RowOutcome { RECORDED, REPEATED, HELD }

    private record RecordedGroup(Map<RowOutcome, Integer> outcomes, Set<String> settled, Set<String> heldKeys) {

        boolean hasNewRows() {
            return outcomes.containsKey(RowOutcome.RECORDED) || outcomes.containsKey(RowOutcome.HELD);
        }
    }

    private record ImportedRow(String fileName, BrokerTrade trade, AssetRequest request, InstrumentAliasKind unresolvedKind) {

        HeldTradeService.FileRow fileRow() {
            return new HeldTradeService.FileRow(fileName, trade.row(), trade.unitDecimals());
        }
    }

    private record CreditRequest(BrokerCredit credit, String stockCode, SecurityMovementRequest request) {
    }

    private record CreditKey(String stockCode, double quantity, double unitCost) {
    }

    private record CreditOutcome(int recorded, int repeated) {

        private static final CreditOutcome NONE = new CreditOutcome(0, 0);
    }

    private RowOutcome recordRow(UserMail userMail, ImportedRow row, LateTradeRebuilds lateRebuilds,
                                 Map<HoldingKey, RefusedLateKey> refusedLateKeys, Set<HoldingKey> heldRefused) {
        AssetRequest request = TradeCollisionRetry.copyOf(row.request());
        if (row.unresolvedKind() != null) {
            if (heldTradeService.isSettled(userMail, request.getIdempotencyKey())) {
                return RowOutcome.REPEATED;
            }
            heldTradeService.holdUnknownInstrument(userMail, request,
                    new HeldTradeService.Origin(HeldTradeSource.BROKER_IMPORT, TradeFlow.V2, row.fileRow()),
                    row.unresolvedKind());
            return RowOutcome.HELD;
        }
        HoldingKey key = keyOf(userMail.getEmail(), request);
        RefusedLateKey refused = refusedLateKeys.get(key);
        if (refused != null && !heldRefused.contains(key)
                && refused.earliestDate().equals(request.getTransactionDate())
                && !heldTradeService.isSettled(userMail, request.getIdempotencyKey())) {
            heldTradeService.holdRebuildRefused(userMail, request,
                    new HeldTradeService.Origin(HeldTradeSource.BROKER_IMPORT, TradeFlow.V2, row.fileRow()),
                    refused.reason());
            heldRefused.add(key);
            return RowOutcome.HELD;
        }
        String answer = portfolioService.addImportedTradeV2(userMail, request, row.fileRow(), lateRebuilds);
        if (PortfolioService.HELD_FOR_ANSWER_MESSAGE.equals(answer)) {
            return RowOutcome.HELD;
        }
        return PortfolioService.REPLAYED_MESSAGE.equals(answer) ? RowOutcome.REPEATED : RowOutcome.RECORDED;
    }
}
