package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import lombok.extern.log4j.Log4j2;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * A bulk upload of years of history replays each affected key once after its rows, not once per row (W-540p). The tail of such
 * an upload is one {@link HoldingReplay#replay(HoldingEntries)} per key, over the whole history at once; this times that tail for
 * five years × 20 keys × 200 trades — 4,000 trades replayed in twenty runs. Held to 1,000 ms for all twenty: one second is the
 * point at which a person waiting on the upload as a single request would notice the tail, and the rows themselves also take time.
 * A choice, not a sourced figure (W-540p). Timings depend on the machine, so this runs only under {@code -Pbenchmark}, as
 * {@code DraftCompletenessBenchmarkTest} does.
 */
@Log4j2
@Tag("benchmark")
class BulkHistoryBenchmarkTest {

    private static final int KEYS = 20;
    private static final int TRADES_PER_KEY = 200;
    private static final int WARM_UP = 20;
    private static final int TIMED = 100;
    private static final double BUDGET_MILLIS = 1000;

    @Test
    void replay_whenFiveYearsOfTwentyKeysAreReplayedOnceEach_staysWithinTheBulkUploadBudget() {
        // Given — 20 keys, each 200 trades over five years, all open
        List<HoldingEntries> keys = new ArrayList<>();
        for (int key = 0; key < KEYS; key++) {
            keys.add(entries("KEY" + key, TRADES_PER_KEY));
        }
        for (int i = 0; i < WARM_UP; i++) {
            replayAll(keys);
        }

        // When
        long[] nanos = new long[TIMED];
        for (int i = 0; i < TIMED; i++) {
            long start = System.nanoTime();
            replayAll(keys);
            nanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(nanos);
        double p99 = nanos[(int) Math.ceil(TIMED * 0.99) - 1] / 1e6;
        log.info("W-540p bulk history: p50 {} ms, p99 {} ms for {} keys × {} trades over {} runs",
                "%.3f".formatted(nanos[TIMED / 2] / 1e6), "%.3f".formatted(p99), KEYS, TRADES_PER_KEY, TIMED);

        // Then
        assertThat(p99).as("bulk-history replay p99 in ms").isLessThan(BUDGET_MILLIS);
    }

    private static void replayAll(List<HoldingEntries> keys) {
        for (HoldingEntries entries : keys) {
            HoldingReplay.replay(entries);
        }
    }

    /** One key's history: alternating buys and sells, about nine days apart, so five years are 200 trades with lots left open. */
    private static HoldingEntries entries(String stockCode, int trades) {
        List<TransactionEntity> rows = new ArrayList<>();
        LocalDate start = LocalDate.of(2020, 1, 1);
        for (int place = 0; place < trades; place++) {
            boolean buy = place % 2 == 0;
            TransactionEntity row = new TransactionEntity();
            row.setId(stockCode + "-" + place);
            row.setEmail("bench@example.com");
            row.setStockCode(stockCode);
            row.setStockName(stockCode);
            row.setExchangeName("NSE");
            row.setBrokerName(BrokerName.ZERODHA);
            row.setAccountHolderId("holder");
            row.setAssetType(AssetType.EQUITY);
            row.setSegment(TradeSegment.DELIVERY);
            row.setTransactionType(buy ? TransactionType.BUY : TransactionType.SELL);
            row.setPrice(100.0 + place);
            row.setQuantity(buy ? 10.0 : 5.0);
            row.setTransactionDate(start.plusDays(place * 9L));
            row.setBrokerCharges(0.0);
            row.setMiscCharges(0.0);
            rows.add(row);
        }
        return new HoldingEntries(rows, Map.of(), List.of());
    }
}
