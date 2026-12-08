package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.parser.FyersTradebook;
import com.thiru.wealthlens.portfolio.service.parser.UpstoxTradebook;
import com.thiru.wealthlens.portfolio.service.parser.ZerodhaTradebook;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Imports a broker's tradebook through V2 (W-440c1 – W-440c4; D-1057 – D-1061): Zerodha's, Upstox's equity and fund statements, and
 * Fyers'. Every row is checked before any is recorded, and one failing
 * check refuses the file (C3a): its layout and cells, its start (C8a), its instruments in the registry (W-440b), and no corporate
 * action already performed after it (C13a). Each row then goes through V2 with W-440a's key, so a file sent again, or one
 * overlapping it, records nothing twice; nothing of the file is kept but those keys (C5a) and the rows held for the owner's answer
 * (W-440e1, D-1063 C16): one resembling a trade entered by hand, and every later row of its stock.
 *
 * <p>A component outside {@link PortfolioService}'s transactions, as {@link TradeCollisionRetry} is: each row is a trade of its own,
 * retried on a collision. So a row V2 refuses after the checks (a sale with no lot) stops the import with the rows before it
 * recorded, and says so; the file sent again after the fix records only the rest.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class BrokerTradebookImport {

    private static final Set<String> FYERS_EXCHANGES = Set.of("NSE", "BSE");

    private final TradeCollisionRetry tradeCollisionRetry;
    private final BrokerImportStartService brokerImportStartService;
    private final InstrumentAliasService instrumentAliasService;
    private final TemporaryTransactionService temporaryTransactionService;
    private final HeldTradeService heldTradeService;
    private final RoundedUnitsSale roundedUnitsSale;
    private final StockRenameService stockRenameService;
    private final AccountHolders accountHolders;

    /**
     * @param exchangeName the exchange of every trade in a Fyers file, which names none (D-1060 C7b); refused for a broker whose file
     *                     names its own
     */
    public String importTrades(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId,
                               Optional<String> exchangeName, MultipartFile file) {
        AccountHolderEntity holder = accountHolders.resolve(userMail.getEmail(), accountHolderId);
        List<BrokerTrade> trades = read(file, brokerName, exchangeName);
        LocalDate start = brokerImportStartService.startOf(userMail, brokerName, holder.getId()).orElseThrow(() ->
                new BadRequestException("No import start is set for " + brokerName + " and this account holder"
                        + ": set it at PUT /api/v1/me/portfolio/broker-import-starts first"));
        List<AssetRequest> requests = new ArrayList<>();
        for (BrokerTrade trade : trades) {
            requireOnOrAfter(trade, start);
            BrokerName aliasBroker = trade.instrumentKind().isBrokersOwn() ? brokerName : null;
            String stockCode = instrumentAliasService.stockCodeOf(trade.instrumentKind(), aliasBroker, trade.instrument())
                    .orElseThrow(() -> new BadRequestException("Row " + trade.row() + ": " + trade.instrumentKind() + " \""
                            + trade.instrument() + "\" is not registered; register it at /api/v1/admin/portfolio/instrument-aliases"));
            requireCurrentCode(trade, stockCode);
            requireNoPerformedActionAfter(userMail, trade, stockCode, brokerName);
            requests.add(asRequest(trade, stockCode, brokerName, holder));
        }
        if (temporaryTransactionService.hasTemporaryTransactions(userMail)) {
            throw new BadRequestException("There are pending temporary transactions; redrive them before importing");
        }
        heldTradeService.requireNoneOpen(userMail, "importing");
        return record(userMail, file.getOriginalFilename(), trades, requests);
    }

    private static List<BrokerTrade> read(MultipartFile file, BrokerName brokerName, Optional<String> exchangeName) {
        if (brokerName != BrokerName.FYERS && exchangeName.isPresent()) {
            throw new BadRequestException("exchangeName is for a Fyers file only; a " + brokerName + " file names each trade's exchange");
        }
        try (InputStream in = file.getInputStream()) {
            return switch (brokerName) {
                case ZERODHA -> ZerodhaTradebook.read(in);
                case UPSTOX -> UpstoxTradebook.read(in);
                case FYERS -> FyersTradebook.read(in, fileExchange(exchangeName));
            };
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }

    /** Fyers names no exchange (D-1060 C7b): the caller names one for the file, NSE or BSE as V2 accepts for equity (D-826). */
    private static String fileExchange(Optional<String> exchangeName) {
        String exchange = exchangeName.orElseThrow(() -> new BadRequestException(
                "exchangeName is required for a Fyers file, which names no exchange: NSE or BSE"));
        if (!FYERS_EXCHANGES.contains(exchange)) {
            throw new BadRequestException("exchangeName \"" + exchange + "\" is not one of " + FYERS_EXCHANGES);
        }
        return exchange;
    }

    private static void requireOnOrAfter(BrokerTrade trade, LocalDate start) {
        if (trade.tradeDate().isBefore(start)) {
            throw new BadRequestException("Row " + trade.row() + ", Trade Date: " + trade.tradeDate() + " is before this account's"
                    + " import start " + start + "; earlier trades were entered by hand");
        }
    }

    /** A retired code is refused before any row is recorded, as the file's other checks are (W-356b Q3a). */
    private void requireCurrentCode(BrokerTrade trade, String stockCode) {
        try {
            stockRenameService.requireCurrentCode(stockCode);
        } catch (IllegalArgumentException retired) {
            throw new BadRequestException("Row " + trade.row() + ": " + retired.getMessage());
        }
    }

    private void requireNoPerformedActionAfter(UserMail userMail, BrokerTrade trade, String stockCode, BrokerName brokerName) {
        temporaryTransactionService.performedActionAfter(userMail, stockCode, trade.tradeDate(), brokerName).ifPresent(
                (CorporateActionEntity action) -> {
                    throw new BadRequestException("Row " + trade.row() + ": " + stockCode + "'s " + action.getType()
                            + " with record date " + action.getRecordDate() + " is already performed, so a trade on "
                            + trade.tradeDate() + " recorded now would miss it");
                });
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
        return request;
    }

    /**
     * In execution order, each a V2 trade keyed as W-440a keys an upload row, under its own prefix so a row entered by hand is told
     * from an imported one (W-440e1): a row resembling one entered by hand is held, and every later row of its stock waits behind it.
     */
    private String record(UserMail userMail, String fileName, List<BrokerTrade> trades, List<AssetRequest> requests) {
        List<Integer> order = new ArrayList<>();
        for (int index = 0; index < trades.size(); index++) {
            order.add(index);
        }
        order.sort(Comparator.comparing(index -> trades.get(index).executedAt()));
        Map<String, Integer> equalRowsSoFar = new HashMap<>();
        Set<String> heldStocks = new HashSet<>();
        Map<RowOutcome, Integer> outcomes = new EnumMap<>(RowOutcome.class);
        List<Integer> heldBackRows = new ArrayList<>();
        for (int index : order) {
            AssetRequest request = requests.get(index);
            // By the holder's id, which a rename leaves alone (W-506); a row recorded before W-505b by the name it had then
            String trade = TradeFingerprint.ofRow(userMail.getEmail(), request, request.getAccountHolderId());
            int occurrence = equalRowsSoFar.merge(trade, 1, Integer::sum);
            List<String> earlierKeys = TradeFingerprint.ofRowBeforeW505b(userMail.getEmail(), request, request.getAccountHolder()).stream()
                    .map(earlier -> HeldTradeService.IMPORT_KEY_PREFIX + earlier + ":" + occurrence).toList();
            request.setIdempotencyKey(heldTradeService.keyKnownBy(userMail, HeldTradeService.IMPORT_KEY_PREFIX + trade + ":" + occurrence,
                    earlierKeys));
            RowOutcome outcome = recordRow(userMail, new ImportedRow(fileName, trades.get(index), request), heldStocks, outcomes);
            outcomes.merge(outcome, 1, Integer::sum);
            if (outcome == RowOutcome.HELD_BACK) {
                heldBackRows.add(trades.get(index).row());
            }
        }
        int held = outcomes.getOrDefault(RowOutcome.HELD, 0);
        log.info("Broker import: {}", outcomes);
        return "From " + fileName + ": " + outcomes.getOrDefault(RowOutcome.RECORDED, 0) + " recorded, "
                + outcomes.getOrDefault(RowOutcome.REPEATED, 0) + " already recorded by an earlier import or upload"
                + (held == 0 ? "" : ", " + held + " held for your answer at GET /api/v1/me/portfolio/held-trades")
                + (heldBackRows.isEmpty() ? "" : ", " + heldBackRows.size() + " held back for a corporate action not yet performed (rows "
                        + heldBackRows.stream().map(String::valueOf).collect(Collectors.joining(", ")) + "): perform it at PUT"
                        + " /api/v1/me/corporate-actions/perform, then redrive at POST /api/v1/me/portfolio/temporary-transactions/redrive");
    }

    private enum RowOutcome { RECORDED, REPEATED, HELD, HELD_BACK }

    private record ImportedRow(String fileName, BrokerTrade trade, AssetRequest request) {

        HeldTradeService.Origin origin() {
            return new HeldTradeService.Origin(HeldTradeSource.BROKER_IMPORT, TradeFlow.V2,
                    new HeldTradeService.FileRow(fileName, trade.row(), trade.unitDecimals()));
        }
    }

    private RowOutcome recordRow(UserMail userMail, ImportedRow row, Set<String> heldStocks, Map<RowOutcome, Integer> outcomes) {
        BrokerTrade trade = row.trade();
        AssetRequest request = row.request();
        if (heldTradeService.isSettled(userMail, request.getIdempotencyKey())) {
            return RowOutcome.REPEATED;
        }
        if (heldStocks.contains(request.getStockCode())) {
            heldTradeService.holdWaiting(userMail, request, row.origin());
            return RowOutcome.HELD;
        }
        Optional<TransactionEntity> resembled = heldTradeService.resembledByHand(userMail, request);
        if (resembled.isPresent()) {
            heldTradeService.holdResembling(userMail, request, row.origin(), resembled.get());
            heldStocks.add(request.getStockCode());
            return RowOutcome.HELD;
        }
        roundedUnitsSale.sellWhatIsHeldWhenRoundingExplainsTheExcess(userMail, request, trade.unitDecimals(), trade.row());
        String answer;
        try {
            answer = tradeCollisionRetry.addImportedTradeV2(userMail, request);
        } catch (IllegalArgumentException refused) {
            throw new BadRequestException("Row " + trade.row() + ": " + refused.getMessage() + ". "
                    + outcomes.getOrDefault(RowOutcome.RECORDED, 0) + " recorded and " + outcomes.getOrDefault(RowOutcome.REPEATED, 0)
                    + " already recorded before it; fix the row and send the file again — rows already recorded are not recorded"
                    + " twice");
        }
        if (PortfolioService.HELD_FOR_CORPORATE_ACTION_MESSAGE.equals(answer)) {
            return RowOutcome.HELD_BACK;
        }
        return PortfolioService.REPLAYED_MESSAGE.equals(answer) ? RowOutcome.REPEATED : RowOutcome.RECORDED;
    }
}
