package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.service.parser.UpstoxTradebook;
import com.thiru.wealthlens.portfolio.service.parser.ZerodhaTradebook;
import com.thiru.wealthlens.shared.dto.enums.AccountType;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Imports a broker's tradebook through V2 (W-440c1, W-440c2; D-1057 – D-1059): Zerodha's, and Upstox's equity statement. Every row is checked before any is recorded, and one failing
 * check refuses the file (C3a): its layout and cells, its start (C8a), its instruments in the registry (W-440b), and no corporate
 * action already performed after it (C13a). Each row then goes through V2 with W-440a's key, so a file sent again, or one
 * overlapping it, records nothing twice; nothing of the file is kept but those keys (C5a).
 *
 * <p>A component outside {@link PortfolioService}'s transactions, as {@link TradeCollisionRetry} is: each row is a trade of its own,
 * retried on a collision. So a row V2 refuses after the checks (a sale with no lot) stops the import with the rows before it
 * recorded, and says so; the file sent again after the fix records only the rest.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class BrokerTradebookImport {

    private final TradeCollisionRetry tradeCollisionRetry;
    private final BrokerImportStartService brokerImportStartService;
    private final InstrumentAliasService instrumentAliasService;
    private final TemporaryTransactionService temporaryTransactionService;

    public String importTrades(UserMail userMail, BrokerName brokerName, String accountHolder, AccountType accountType,
                               MultipartFile file) {
        if (brokerName != BrokerName.ZERODHA && brokerName != BrokerName.UPSTOX) {
            throw new BadRequestException("A " + brokerName + " tradebook is not imported yet; ZERODHA and UPSTOX are");
        }
        if (accountHolder == null || accountHolder.isBlank()) {
            throw new BadRequestException("accountHolder is required: a broker's file names no holder");
        }
        List<BrokerTrade> trades = read(file, brokerName);
        LocalDate start = brokerImportStartService.startOf(userMail, brokerName, accountHolder).orElseThrow(() ->
                new BadRequestException("No import start is set for " + brokerName + " and " + accountHolder
                        + ": set it at PUT /api/v1/me/portfolio/broker-import-starts first"));
        List<AssetRequest> requests = new ArrayList<>();
        for (BrokerTrade trade : trades) {
            requireOnOrAfter(trade, start);
            BrokerName aliasBroker = trade.instrumentKind().isBrokersOwn() ? brokerName : null;
            String stockCode = instrumentAliasService.stockCodeOf(trade.instrumentKind(), aliasBroker, trade.instrument())
                    .orElseThrow(() -> new BadRequestException("Row " + trade.row() + ": " + trade.instrumentKind() + " \""
                            + trade.instrument() + "\" is not registered; register it at /api/v1/admin/portfolio/instrument-aliases"));
            requireNoPerformedActionAfter(userMail, trade, stockCode, brokerName);
            requests.add(asRequest(trade, stockCode, brokerName, accountHolder, accountType));
        }
        if (temporaryTransactionService.hasTemporaryTransactions(userMail)) {
            throw new BadRequestException("There are pending temporary transactions; redrive them before importing");
        }
        return record(userMail, file.getOriginalFilename(), trades, requests);
    }

    private static List<BrokerTrade> read(MultipartFile file, BrokerName brokerName) {
        try (InputStream in = file.getInputStream()) {
            return brokerName == BrokerName.ZERODHA ? ZerodhaTradebook.read(in) : UpstoxTradebook.read(in);
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }

    private static void requireOnOrAfter(BrokerTrade trade, LocalDate start) {
        if (trade.tradeDate().isBefore(start)) {
            throw new BadRequestException("Row " + trade.row() + ", Trade Date: " + trade.tradeDate() + " is before this account's"
                    + " import start " + start + "; earlier trades were entered by hand");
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

    private static AssetRequest asRequest(BrokerTrade trade, String stockCode, BrokerName brokerName, String accountHolder,
                                          AccountType accountType) {
        AssetRequest request = new AssetRequest();
        request.setStockCode(stockCode);
        request.setStockName(trade.name());
        request.setExchangeName(trade.exchange());
        request.setBrokerName(brokerName);
        request.setAccountHolder(accountHolder);
        request.setAccountType(accountType);
        request.setAssetType(trade.assetType());
        request.setTransactionType(trade.side());
        request.setQuantity(trade.quantity());
        request.setPrice(trade.price());
        request.setTransactionDate(trade.tradeDate());
        request.setOrderId(trade.orderId());
        request.setOrderExecutionDateTime(trade.executedAt());
        return request;
    }

    /** In execution order, each a V2 trade keyed as W-440a keys an upload row. */
    private String record(UserMail userMail, String fileName, List<BrokerTrade> trades, List<AssetRequest> requests) {
        List<Integer> order = new ArrayList<>();
        for (int index = 0; index < trades.size(); index++) {
            order.add(index);
        }
        order.sort(Comparator.comparing(index -> trades.get(index).executedAt()));
        Map<String, Integer> equalRowsSoFar = new HashMap<>();
        int recorded = 0;
        int repeated = 0;
        for (int index : order) {
            AssetRequest request = requests.get(index);
            String trade = TradeFingerprint.ofRow(userMail.getEmail(), request);
            request.setIdempotencyKey("upload-trade:" + trade + ":" + equalRowsSoFar.merge(trade, 1, Integer::sum));
            String answer;
            try {
                answer = tradeCollisionRetry.addTransactionV2(userMail, request);
            } catch (IllegalArgumentException refused) {
                throw new BadRequestException("Row " + trades.get(index).row() + ": " + refused.getMessage() + ". " + recorded
                        + " recorded and " + repeated + " already recorded before it; fix the row and send the file again —"
                        + " rows already recorded are not recorded twice");
            }
            if (PortfolioService.REPLAYED_MESSAGE.equals(answer)) {
                repeated++;
            } else {
                recorded++;
            }
        }
        log.info("Broker import: {} recorded, {} already recorded", recorded, repeated);
        return "From " + fileName + ": " + recorded + " recorded, " + repeated + " already recorded by an earlier import or upload";
    }
}
