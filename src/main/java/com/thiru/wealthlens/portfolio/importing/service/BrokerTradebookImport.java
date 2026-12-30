package com.thiru.wealthlens.portfolio.importing.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.holding.service.OpeningSuggestions;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateRebuildRefusedException;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateTradeRebuilds;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Resolved;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.ImportRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.RefusedStock;
import com.thiru.wealthlens.portfolio.importing.dto.TradebookCheck;
import com.thiru.wealthlens.portfolio.importing.dto.TradebookImportAnswer;
import com.thiru.wealthlens.portfolio.importing.service.BrokerCreditImport.CreditOutcome;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.importing.service.parser.BrokerTradebookRegistry;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PendingTradeRelease;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.portfolio.trade.service.TradeCollisionRetry;
import com.thiru.wealthlens.portfolio.trade.service.TradeFingerprint;
import com.thiru.wealthlens.portfolio.trade.service.intake.InsideTenderWindow;
import com.thiru.wealthlens.portfolio.trade.service.intake.SameDaySetOff;
import com.thiru.wealthlens.portfolio.trade.service.intake.TenderPairOrder;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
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
 * {@link BrokerCreditImport} before the file's trades so a sale in the same file finds its shares. A Zerodha buyback row waits for the
 * owner's answer like any sale inside a stored buyback's window, and is refused when none is stored (W-540q8). A row of any kind whose
 * instrument is not on file is held until it is (W-596, W-650d).
 *
 * <p>Rows of a holding family record in one transaction, retried as a group on a collision. A refusal rolls back that family
 * and leaves the other families free to record.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class BrokerTradebookImport {

    private final TradeCollisionRetry tradeCollisionRetry;
    private final BrokerImportStartService brokerImportStartService;
    private final InstrumentAliasService instrumentAliasService;
    private final InstrumentService instrumentService;
    private final HeldTradeService heldTradeService;
    private final AccountHolders accountHolders;
    private final BrokerTradebookRegistry brokerTradebookRegistry;
    private final PortfolioService portfolioService;
    private final BrokerCreditImport brokerCreditImport;
    private final HoldingKeyLock holdingKeyLock;
    private final PlatformTransactionManager transactionManager;
    private final TenderPairOrder tenderPairOrder;
    private final SameDaySetOff sameDaySetOff;
    private final ImportFileReads importFileReads;
    private final HoldingRebuildDryRun holdingRebuildDryRun;
    private final CoveredPeriods coveredPeriods;
    private final PendingTradeRelease pendingTradeRelease;
    private final OpeningSuggestions openingSuggestions;

    private record ImportedFile(String holderId, String summary, RecordSummary rows, CreditOutcome credits) {
    }

    /**
     * @param exchangeName the exchange of every trade in a Fyers file, which names none (D-1060 C7b); refused for a broker whose file
     *                     names its own
     * @param ipoCreditDates each IPO row's depository credit date, repeated as {@code SYMBOL:yyyy-MM-dd} (W-540l2); an Upstox row's
     *                       is named by its scrip code (W-540q8)
     */
    public TradebookImportAnswer importTrades(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId,
                               Optional<String> exchangeName, List<String> ipoCreditDates, MultipartFile file, BrokerImportPeriod period) {
        ImportedFile imported = importFileReads.during(() ->
                importFile(userMail, brokerName, accountHolderId, exchangeName, ipoCreditDates, file, period));
        int recorded = pendingTradeRelease.checkOpeningsAfterImport(userMail, brokerName, imported.holderId());
        int suggestible = openingSuggestions.countSuggestibleHeldSales(
                userMail.getEmail(), brokerName, imported.holderId(), imported.rows().heldKeys());
        String summary = imported.summary();
        if (suggestible > 0) {
            summary += "\n" + suggestible + " held: no holding before them; see GET /api/v1/me/portfolio/opening-suggestions";
        }
        if (recorded > 0) {
            summary += "\nOpening backfill: " + recorded + " recorded";
        }
        Map<RowOutcome, Integer> rows = imported.rows().outcomes();
        CreditOutcome credits = imported.credits();
        return new TradebookImportAnswer(rows.getOrDefault(RowOutcome.RECORDED, 0), rows.getOrDefault(RowOutcome.REPEATED, 0),
                rows.getOrDefault(RowOutcome.HELD, 0),
                new TradebookImportAnswer.IpoCredits(credits.recorded(), credits.repeated(), credits.held()),
                recorded, imported.rows().refusals(), imported.rows().refusedStocks(), summary);
    }

    private ImportedFile importFile(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId,
                              Optional<String> exchangeName, List<String> ipoCreditDates, MultipartFile file, BrokerImportPeriod period) {
        AccountHolderEntity holder = accountHolders.resolve(userMail.getEmail(), accountHolderId);
        BrokerTradebook tradebook = read(file, brokerName, exchangeName, period.isStated());
        Optional<Resolved> coverage = period.resolve(tradebook);
        LocalDate start = brokerImportStartService.requireStart(userMail, brokerName, holder.getId());
        Map<String, LocalDate> creditDates = parseCreditDates(ipoCreditDates);
        List<BrokerCreditImport.CreditRow> credits = brokerCreditImport.rows(brokerName, holder, tradebook.credits(), creditDates);
        FileRows rows = rowsOf(tradebook, brokerName, holder);
        Optional<LocalDate> earlier = coverage.map(resolved -> resolved.range().coversFrom()).filter(date -> date.isBefore(start));
        if (earlier.isPresent()) {
            brokerImportStartService.requireNoHandEntry(userMail, brokerName, holder.getId(), start);
        }
        FileStart fileStart = new FileStart(userMail, brokerName, holder.getId(), earlier);
        String fileName = file.getOriginalFilename();
        CreditOutcome creditOutcome = recordCredits(userMail, fileName, credits, fileStart);
        Runnable recordCoverage = () -> coverage.ifPresent(resolved -> coveredPeriods.record(userMail.getEmail(),
                brokerName, holder.getId(), Objects.toString(fileName, ""), resolved));
        RecordSummary recorded = record(userMail, fileName, tradebook.trades(), rows.requests(), rows.unresolvedKinds(), creditOutcome,
                new FileWrites(fileStart, recordCoverage));
        return new ImportedFile(holder.getId(), fileStart.appendTo(recorded.summary()), recorded, creditOutcome);
    }

    /** The file's trades as requests, in its order, each with the kind of alias that found no stock, or null where one did. */
    private record FileRows(List<AssetRequest> requests, List<InstrumentAliasKind> unresolvedKinds) {
    }

    private FileRows rowsOf(BrokerTradebook tradebook, BrokerName brokerName, AccountHolderEntity holder) {
        List<AssetRequest> requests = new ArrayList<>();
        List<InstrumentAliasKind> unresolvedKinds = new ArrayList<>();
        Map<Instrument, Optional<String>> stockCodes = new HashMap<>();
        Set<String> currentCodes = new LinkedHashSet<>();
        for (BrokerTrade trade : tradebook.trades()) {
            stockCodes.computeIfAbsent(new Instrument(trade.instrumentKind(), trade.instrument()), alias ->
                    instrumentAliasService.stockCodeOf(alias.kind(), brokerName, alias.value()));
        }
        importFileReads.readActionsOf(stockCodes.values().stream().flatMap(Optional::stream).collect(Collectors.toSet()));
        for (BrokerTrade trade : tradebook.trades()) {
            Optional<String> resolved = stockCodes.get(new Instrument(trade.instrumentKind(), trade.instrument()));
            if (resolved.isPresent()) {
                String stockCode = resolved.get();
                if (trade.settlement() == TradeSettlement.BUYBACK) {
                    requireStoredBuyback(trade, stockCode);
                }
                if (currentCodes.add(stockCode)) {
                    brokerCreditImport.requireCurrentCode(trade.row(), stockCode);
                }
                requests.add(asRequest(trade, stockCode, brokerName, holder));
                unresolvedKinds.add(null);
            } else {
                requests.add(asRequest(trade, trade.instrument(), brokerName, holder));
                unresolvedKinds.add(trade.instrumentKind());
            }
        }
        return new FileRows(requests, unresolvedKinds);
    }

    /**
     * Reads a file as {@link #importTrades} would and says which of its trades an earlier import settled, recording nothing (W-725). It
     * needs no import start, and refuses a file the import would refuse for its layout, a renamed stock or an unknown buyback.
     */
    public TradebookCheck check(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId, Optional<String> exchangeName,
                                MultipartFile file) {
        AccountHolderEntity holder = accountHolders.resolve(userMail.getEmail(), accountHolderId);
        BrokerTradebook tradebook = read(file, brokerName, exchangeName, false);
        return importFileReads.during(() -> {
            FileRows rows = rowsOf(tradebook, brokerName, holder);
            Set<String> settled = assignTradeKeys(userMail, rows.requests(), tenderPairOrder.order(rows.requests()));
            List<TradebookCheck.Row> trades = IntStream.range(0, rows.requests().size()).mapToObj(index -> {
                AssetRequest request = rows.requests().get(index);
                return new TradebookCheck.Row(tradebook.trades().get(index).row(),
                        rows.unresolvedKinds().get(index) == null ? request.getStockCode() : null, request.getStockName(),
                        request.getTransactionType(), request.getTransactionDate(), request.getExchangeName(), request.getQuantity(),
                        request.getPrice(), settled.contains(request.getIdempotencyKey()));
            }).toList();
            int alreadyRecorded = Math.toIntExact(trades.stream().filter(TradebookCheck.Row::alreadyRecorded).count());
            return new TradebookCheck(holder.getId(), trades.size() - alreadyRecorded, alreadyRecorded, tradebook.credits().size(), trades);
        });
    }

    private BrokerTradebook read(MultipartFile file, BrokerName brokerName, Optional<String> exchangeName, boolean allowEmpty) {
        FileRefusal.requireContent(file);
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

    /** A buyback row becomes the owner's to answer only inside a stored buyback; without one it would be recorded as a market sale. */
    private void requireStoredBuyback(BrokerTrade trade, String code) {
        boolean stored = importFileReads.actions(code, CorporateActionType.TENDER_ACTIONS).stream()
                .anyMatch(action -> InsideTenderWindow.windowCovers(action, trade.tradeDate()));
        if (!stored) {
            throw ImportRefusal.atRow(ImportRefusal.Reason.BUYBACK_NOT_ON_FILE, trade.row(), code, trade.tradeDate(),
                    "Row " + trade.row() + ": a buyback of " + code + " on " + trade.tradeDate()
                    + ", but no stored buyback's window covers that date; record the company's buyback first, then send the file again");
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

    private CreditOutcome recordCredits(UserMail userMail, String fileName, List<BrokerCreditImport.CreditRow> credits, FileStart fileStart) {
        if (credits.isEmpty()) {
            return CreditOutcome.NONE;
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        WriteAttempt<CreditOutcome> attempt = tradeCollisionRetry.attempt(() -> template.execute(status -> {
            Optional<String> move = fileStart.move();
            CreditOutcome result = brokerCreditImport.recordUnderLock(userMail, fileName, credits);
            if (!result.wroteRows() && move.isPresent()) {
                status.setRollbackOnly();
            }
            return new WriteAttempt<>(result, move);
        }));
        CreditOutcome outcome = Objects.requireNonNull(attempt).result();
        if (outcome.wroteRows()) {
            fileStart.committed(attempt.move());
        }
        return outcome;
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
        List<RefusedStock> refusedStocks = new ArrayList<>();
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
                refusedStocks.add(refusedStock(refused, group.getValue()));
            }
        }
        if (!refusals.isEmpty() && outcomes.getOrDefault(RowOutcome.RECORDED, 0) == 0
                && outcomes.getOrDefault(RowOutcome.HELD, 0) == 0 && !creditOutcome.wroteRows()) {
            throw ImportRefusal.everyStock(named(refusedStocks), String.join("\n", refusals));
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
        return new RecordSummary(String.join("\n", lines), heldKeys, outcomes, refusals, named(refusedStocks));
    }

    private List<RefusedStock> named(List<RefusedStock> stocks) {
        if (stocks.isEmpty()) {
            return stocks;
        }
        Map<String, String> names = instrumentService.namesOf(stocks.stream().map(RefusedStock::stockCode).filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        return stocks.stream().map(stock -> stock.withStockName(names.get(stock.stockCode()))).toList();
    }

    /** The stock and row the refusal names, or the group's first row where the group as a whole was refused. */
    private static RefusedStock refusedStock(BadRequestException refused, List<ImportedRow> rows) {
        if (refused instanceof ExplainedRefusalException explained && explained.getFacts() instanceof RefusedStock stock) {
            return stock;
        }
        ImportedRow first = rows.getFirst();
        return RefusedStock.of(first.request().getStockCode(), first.trade().row(), rows.size(), refused);
    }

    private static Set<Integer> neverNetted(List<BrokerTrade> trades) {
        return IntStream.range(0, trades.size()).filter(index -> trades.get(index).settlement() != TradeSettlement.NETTED)
                .boxed().collect(Collectors.toSet());
    }

    private record RecordSummary(String summary, Set<String> heldKeys, Map<RowOutcome, Integer> outcomes, List<String> refusals,
                                 List<RefusedStock> refusedStocks) {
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
        log.info("Broker import: {}; IPO credits: {}", outcomes, creditOutcome);
        String tradeSummary = outcomes.getOrDefault(RowOutcome.RECORDED, 0) + " recorded, "
                + outcomes.getOrDefault(RowOutcome.REPEATED, 0) + " already recorded by an earlier import or upload"
                + (held == 0 ? "" : ", " + held + " held for your answer at GET /api/v1/me/portfolio/pending-trades");
        if (creditOutcome.equals(CreditOutcome.NONE)) {
            return "From " + fileName + ": " + tradeSummary;
        }
        String creditSummary = creditOutcome.recorded()
                + (creditOutcome.recorded() == 1 ? " IPO credit recorded, " : " IPO credits recorded, ")
                + creditOutcome.repeated() + " already recorded"
                + (creditOutcome.held() == 0 ? "" : ", " + creditOutcome.held() + " held until its stock is on file");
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
                throw new ExplainedRefusalException(row.request().getStockCode() + ": row " + row.trade().row() + ": " + refused.getMessage()
                        + "; its " + rows.size() + " rows in this file were not recorded — fix the row and send the file again,"
                        + " rows already recorded are not recorded twice",
                        RefusedStock.of(row.request().getStockCode(), row.trade().row(), rows.size(), refused));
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

    private record Instrument(InstrumentAliasKind kind, String value) {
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

    private RowOutcome recordRow(UserMail userMail, ImportedRow row, LateTradeRebuilds lateRebuilds,
                                 Map<HoldingKey, RefusedLateKey> refusedLateKeys, Set<HoldingKey> heldRefused) {
        AssetRequest request = TradeCollisionRetry.copyOf(row.request());
        if (row.unresolvedKind() != null) {
            if (heldTradeService.isSettled(userMail, request.getIdempotencyKey())) {
                return RowOutcome.REPEATED;
            }
            heldTradeService.holdUnknownInstrument(userMail, request,
                    new HeldTradeService.Origin(HeldTradeSource.BROKER_IMPORT, TradeFlow.V2, row.fileRow()),
                    row.unresolvedKind(), row.trade().settlement());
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
