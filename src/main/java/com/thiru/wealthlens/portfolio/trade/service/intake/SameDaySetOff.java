package com.thiru.wealthlens.portfolio.trade.service.intake;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.AssetRequestConverter;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Sets one day's purchases of a share off against its sales in a broker's file (W-616). The exchange delivers only the net quantity,
 * whatever the order was called, so the quantity bought and sold on one day is intraday and only the rest is a delivery
 * ({@code sources/2026-12-22-same-day-settlement.md}). The earliest rows are matched first, within one exchange.
 */
@Component
@RequiredArgsConstructor
public class SameDaySetOff {

    /** Added to a row's idempotency key for the intraday part split from it. */
    public static final String INTRADAY_KEY_SUFFIX = ":intraday";
    /** Upstox's and Fyers' files name no series, so such a share cannot be told from the row; Zerodha's rows of one are left out. */
    private static final String TRADE_FOR_TRADE_NOTE = "Check those days if a share was in the trade-for-trade segment that day:"
            + " there every trade is delivered, so none is intraday";

    private final ImportFileReads importFileReads;
    private final HeldTradeService heldTradeService;

    /**
     * A file's rows as they are to be recorded.
     *
     * @param notes what the owner is told: each day set off, and each day left as the file has it because of an earlier entry
     */
    public record Outcome(List<Part> parts, List<String> notes) {
    }

    /** One trade to record: a whole row, or the intraday or the delivered part of one. {@code index} is the row's place in the file's requests. */
    public record Part(int index, AssetRequest request) {
    }

    private record ShareDay(String stockCode, BrokerName broker, String holderId, String exchange, LocalDate date) {

        private static ShareDay of(AssetRequest request) {
            return new ShareDay(request.getStockCode(), request.getBrokerName(), request.getAccountHolderId(),
                    request.getExchangeName(), request.getTransactionDate());
        }
    }

    /**
     * @param order   the rows' recording order, as indexes into {@code requests}; each row already carries its idempotency key
     * @param settled the keys an earlier import settled
     * @param neverNetted the rows, as indexes into {@code requests}, whose file says they were settled on their own (W-540q8)
     */
    public Outcome of(UserMail userMail, List<AssetRequest> requests, List<Integer> order, Set<String> settled,
                      Set<Integer> neverNetted) {
        Map<ShareDay, List<Integer>> days = new LinkedHashMap<>();
        for (int index : order) {
            AssetRequest request = requests.get(index);
            if (request.getAssetType() == AssetType.EQUITY && request.getTradeNature() != TradeNature.INTRADAY
                    && !neverNetted.contains(index)) {
                days.computeIfAbsent(ShareDay.of(request), day -> new ArrayList<>()).add(index);
            }
        }
        List<String> notes = new ArrayList<>();
        Map<Integer, Double> intradayByRow = new HashMap<>();
        Map<Integer, List<Integer>> matchedDayByFirstRow = new HashMap<>();
        days.forEach((day, rows) -> {
            double matched = Math.min(quantity(requests, rows, TransactionType.BUY), quantity(requests, rows, TransactionType.SELL));
            if (matched > 0 && canSetOff(userMail, day, rows.stream().map(requests::get).toList(), settled, notes)) {
                take(requests, rows, TransactionType.BUY, matched, intradayByRow);
                take(requests, rows, TransactionType.SELL, matched, intradayByRow);
                matchedDayByFirstRow.put(rows.getFirst(), rows);
                notes.add(plain(matched) + " " + day.stockCode() + " bought and sold on " + day.date() + " recorded as intraday");
            }
        });
        if (!intradayByRow.isEmpty()) {
            notes.add(TRADE_FOR_TRADE_NOTE);
        }
        return new Outcome(parts(requests, order, intradayByRow, matchedDayByFirstRow), notes);
    }

    private static double quantity(List<AssetRequest> requests, List<Integer> rows, TransactionType side) {
        return rows.stream().map(requests::get).filter(request -> request.getTransactionType() == side)
                .mapToDouble(AssetRequest::getQuantity).sum();
    }

    private boolean canSetOff(UserMail userMail, ShareDay day, List<AssetRequest> rows, Set<String> settled, List<String> notes) {
        long known = rows.stream().filter(row -> settled.contains(row.getIdempotencyKey())).count();
        if (known == rows.size() || mayBeATender(day, rows)) {
            return false;
        }
        if (known > 0) {
            notes.add(notSetOff(day, "part of that day was recorded by an earlier import"));
            return false;
        }
        if (rows.stream().anyMatch(row -> heldTradeService.resembledByHand(userMail, row).isPresent())) {
            notes.add(notSetOff(day, "a trade of that day was entered by hand"));
            return false;
        }
        return true;
    }

    private static String notSetOff(ShareDay day, String reason) {
        return day.stockCode() + " was bought and sold on " + day.date() + " but is recorded as delivery: " + reason;
    }

    /** A sale into a buyback and its returned shares also read as a sale and a buy of one day; those are held for the owner's answer. */
    private boolean mayBeATender(ShareDay day, List<AssetRequest> rows) {
        boolean insideWindow = importFileReads.actions(day.stockCode(), CorporateActionType.TENDER_ACTIONS).stream()
                .anyMatch(action -> InsideTenderWindow.windowCovers(action, day.date()));
        return insideWindow || rows.stream().filter(row -> row.getTransactionType() == TransactionType.SELL)
                .anyMatch(sale -> rows.stream().filter(row -> row.getTransactionType() == TransactionType.BUY)
                        .anyMatch(buy -> DoubleUtil.equal(buy.getQuantity(), sale.getQuantity())
                                && DoubleUtil.equal(buy.getPrice(), sale.getPrice())));
    }

    private static void take(List<AssetRequest> requests, List<Integer> rows, TransactionType side, double matched,
                             Map<Integer, Double> intradayByRow) {
        double left = matched;
        for (int index : rows) {
            AssetRequest request = requests.get(index);
            if (request.getTransactionType() == side && left > 0) {
                double taken = Math.min(left, request.getQuantity());
                intradayByRow.put(index, taken);
                left -= taken;
            }
        }
    }

    /** An intraday sale is recorded only after the day's intraday buys, so a matched day's buys come first even when the sale did. */
    private static List<Part> parts(List<AssetRequest> requests, List<Integer> order, Map<Integer, Double> intradayByRow,
                                    Map<Integer, List<Integer>> matchedDayByFirstRow) {
        List<Part> parts = new ArrayList<>();
        Set<Integer> whollyIntraday = new HashSet<>();
        for (int index : order) {
            List<Integer> day = matchedDayByFirstRow.getOrDefault(index, List.of());
            Stream.of(TransactionType.BUY, TransactionType.SELL)
                    .flatMap(side -> day.stream().filter(row -> requests.get(row).getTransactionType() == side))
                    .filter(intradayByRow::containsKey)
                    .forEach(row -> {
                        parts.add(new Part(row, intradayPart(requests.get(row), intradayByRow.get(row))));
                        if (DoubleUtil.equal(intradayByRow.get(row), requests.get(row).getQuantity())) {
                            whollyIntraday.add(row);
                        }
                    });
            if (!whollyIntraday.contains(index)) {
                parts.add(new Part(index, deliveredPart(requests.get(index), intradayByRow.getOrDefault(index, 0.0))));
            }
        }
        return parts;
    }

    /** The delivered part keeps the row's key and the intraday part is keyed from it, so the same file sent again finds the row settled. */
    private static AssetRequest intradayPart(AssetRequest row, double quantity) {
        AssetRequest part = AssetRequestConverter.copyOf(row);
        part.setTradeNature(TradeNature.INTRADAY);
        if (!DoubleUtil.equal(quantity, row.getQuantity())) {
            part.setQuantity(quantity);
            part.setIdempotencyKey(row.getIdempotencyKey() + INTRADAY_KEY_SUFFIX);
        }
        return part;
    }

    private static AssetRequest deliveredPart(AssetRequest row, double intraday) {
        if (intraday == 0) {
            return row;
        }
        AssetRequest part = AssetRequestConverter.copyOf(row);
        part.setQuantity(row.getQuantity() - intraday);
        return part;
    }

    private static String plain(double quantity) {
        return BigDecimal.valueOf(quantity).stripTrailingZeros().toPlainString();
    }
}
