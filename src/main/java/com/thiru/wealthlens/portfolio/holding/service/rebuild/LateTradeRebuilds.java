package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The keys a bulk route recorded a late trade for, and the earliest such date per key, so each key is replayed once after all the
 * route's rows instead of once per row (W-540p). One instance per import; the keys are handed back in
 * {@link HoldingKey#READING_ORDER}, so a route locks and rebuilds them in the one order everywhere.
 */
public class LateTradeRebuilds {

    private final Map<HoldingKey, LocalDate> earliest = new LinkedHashMap<>();

    /** Notes that {@code key} needs a rebuild for a trade dated {@code tradeDate}, keeping the earliest date seen for it. */
    public void note(HoldingKey key, LocalDate tradeDate) {
        earliest.merge(key, tradeDate, (kept, other) -> kept.isBefore(other) ? kept : other);
    }

    /** Each noted key with its earliest late date, in {@link HoldingKey#READING_ORDER}. */
    public List<Map.Entry<HoldingKey, LocalDate>> inReadingOrder() {
        return earliest.entrySet().stream().sorted(Map.Entry.comparingByKey(HoldingKey.READING_ORDER)).toList();
    }
}
