package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.service.parser.FyersTradebook;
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
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Imports a broker's tradebook through V2 (W-440c1 – W-440c4; D-1057 – D-1061): Zerodha's, Upstox's equity and fund statements, and
 * Fyers'. Every row is checked before any is recorded, and one failing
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

    /** Binary arithmetic's own error on sums of a few decimals, far below any unit a file writes. */
    private static final double ROUNDING_SLACK = 1e-9;

    private static final Set<String> FYERS_EXCHANGES = Set.of("NSE", "BSE");

    private final TradeCollisionRetry tradeCollisionRetry;
    private final BrokerImportStartService brokerImportStartService;
    private final InstrumentAliasService instrumentAliasService;
    private final TemporaryTransactionService temporaryTransactionService;
    private final PortfolioRepository portfolioRepository;

    /**
     * @param exchangeName the exchange of every trade in a Fyers file, which names none (D-1060 C7b); refused for a broker whose file
     *                     names its own
     */
    public String importTrades(UserMail userMail, BrokerName brokerName, String accountHolder, AccountType accountType,
                               Optional<String> exchangeName, MultipartFile file) {
        if (accountHolder == null || accountHolder.isBlank()) {
            throw new BadRequestException("accountHolder is required: a broker's file names no holder");
        }
        List<BrokerTrade> trades = read(file, brokerName, exchangeName);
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

    /**
     * A fund sale whose file rounds units (D-1060, the owner's C6a ruling: "should not cause issue at sell record time"): each units
     * value written to {@code d} decimals is within half of {@code 10^-d} of the true count, so a sale can be written above what its n
     * lots hold by up to {@code (n + 1) × 0.5 × 10^-d} with no unit sold that was not held. Within that, the sale takes every unit held,
     * its money unchanged — the price becomes that over the units held; beyond it, V2 refuses the sale as it would any other. Its key
     * was taken from the row as written, before this, so the file sent again still finds it.
     */
    private void sellWhatIsHeldWhenRoundingExplainsTheExcess(UserMail userMail, BrokerTrade trade, AssetRequest request) {
        if (trade.side() != TransactionType.SELL || trade.unitDecimals() == null) {
            return;
        }
        List<AssetEntity> lots = portfolioRepository.findEligibleHoldingsForSell(userMail.getEmail(), request.getStockCode(),
                request.getBrokerName(), request.getAccountHolder(), request.getTransactionDate());
        double held = lots.stream().mapToDouble(AssetEntity::getQuantity).sum();
        double rounding = (lots.size() + 1) * 0.5 * Math.pow(10, -trade.unitDecimals());
        double excess = trade.quantity() - held;
        if (held > 0 && excess > 0 && excess <= rounding + ROUNDING_SLACK) {
            request.setQuantity(held);
            request.setPrice(trade.quantity() * trade.price() / held);
            log.info("Row {}: sale of {} units written, {} held; within rounding, every unit held is sold", trade.row(),
                    trade.quantity(), held);
        }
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
            sellWhatIsHeldWhenRoundingExplainsTheExcess(userMail, trades.get(index), request);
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
