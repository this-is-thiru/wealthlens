package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The keys a bulk route rebuilds once each after its rows, not once per row (W-540p). */
class LateTradeRebuildsTest {

    private static final HoldingKey INFY = new HoldingKey("a@example.com", "INFY", BrokerName.ZERODHA, "h");
    private static final HoldingKey ACME = new HoldingKey("a@example.com", "ACME", BrokerName.ZERODHA, "h");

    @Test
    void note_whenAKeyIsNotedTwice_keepsItsEarliestDate() {
        LateTradeRebuilds late = new LateTradeRebuilds();
        late.note(INFY, LocalDate.of(2024, 5, 1));
        late.note(INFY, LocalDate.of(2024, 3, 1));

        assertThat(late.inReadingOrder()).containsExactly(Map.entry(INFY, LocalDate.of(2024, 3, 1)));
    }

    @Test
    void inReadingOrder_whenKeysAreNotedOutOfOrder_returnsThemByStockThenBrokerThenHolder() {
        LateTradeRebuilds late = new LateTradeRebuilds();
        late.note(INFY, LocalDate.of(2024, 3, 1));
        late.note(ACME, LocalDate.of(2024, 2, 1));

        assertThat(late.inReadingOrder()).extracting(Map.Entry::getKey).containsExactly(ACME, INFY);
    }
}
