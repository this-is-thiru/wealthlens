package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.SideCharges;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayTradeDay;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.service.IntradayTradesService;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.ComputationRefusal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** What the portfolio's intraday days become in the engine's terms (W-621, D-1556); figures from {@code plans/W-621.md (tag docs-history-m6)}. */
@ExtendWith(MockitoExtension.class)
class IntradayTradesAdapterTest {

    private static final String EMAIL = "owner@example.com";
    private static final TradeHolder HOLDER = new TradeHolder("holder-1");
    private static final LocalDate DAY = LocalDate.of(2026, 6, 10);

    @Mock
    private IntradayTradesService intradayTradesService;
    @Mock
    private InstrumentService instrumentService;
    @InjectMocks
    private IntradayTradesAdapter adapter;

    private void published(double bought, double sold, SideCharges acquisition, SideCharges transfer) {
        when(intradayTradesService.tradesFor(EMAIL, "2026-2027", HOLDER)).thenReturn(List.of(new IntradayTradeDay("INFY",
                BrokerName.ZERODHA, DAY, bought, sold, bought * 1000, sold * 1080, acquisition, transfer)));
    }

    @Test
    void tradesFor_whenADayIsSquaredOff_passesItsValuesAndEachSidesCharges() {
        // Given
        published(100, 100, new SideCharges(Map.of("BROKERAGE", 20.0), 0), new SideCharges(Map.of("STT", 27.0), 50));

        // When
        List<IntradayTrade> trades = adapter.tradesFor(EMAIL, HOLDER, TaxYearId.of(2026));

        // Then — the untyped 50 passes as MISC, for the rule data to leave undeducted
        assertThat(trades).containsExactly(new IntradayTrade("INFY", DAY, Money.of("108000"), Money.of("100000"), List.of(
                new Charge(ChargeSide.ACQUISITION, "BROKERAGE", Money.of("20")),
                new Charge(ChargeSide.TRANSFER, "STT", Money.of("27")),
                new Charge(ChargeSide.TRANSFER, "MISC", Money.of("50")))));
    }

    @Test
    void tradesFor_whenMoreWasBoughtThanSold_refusesTheYearNamingTheDay() {
        // Given
        published(100, 60, SideCharges.NONE, SideCharges.NONE);
        when(instrumentService.namesOf(Set.of("INFY"))).thenReturn(Map.of("INFY", "Infosys Limited"));

        // When / Then
        assertThatThrownBy(() -> adapter.tradesFor(EMAIL, HOLDER, TaxYearId.of(2026)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INFY on 2026-06-10 at ZERODHA are not squared off: 100.0 bought, 60.0 sold")
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts()).isEqualTo(new ComputationRefusal(
                        ComputationRefusal.Reason.SAME_DAY_TRADES_NOT_MATCHED, Optional.of("INFY"), Optional.of(DAY), Optional.empty(),
                        Optional.of("Infosys Limited")));
    }
}
