package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesRequest;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * An exchange-traded fund charged as a fund's unit (W-651) on the shipped cards, recorded and simulated alike. By hand, on Zerodha's card
 * of 2025-04: 100 bought at ₹250 cost exchange 0.74, SEBI and IPFT 0.03 each, stamp duty 4, GST 0.14 = ₹4.94, with no securities transaction
 * tax; sold at ₹300 they bear 0.001% = ₹0.30, a line of ₹0, exchange 0.89, 0.03 twice, DP 13 and GST 2.51 = ₹16.46.
 */
class ExchangeTradedFundChargesIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String FUND = "INDEXETF";
    private static final String FUND_WITHOUT_FIGURES = "NEWETF";

    @Autowired
    private InstrumentFundSharesService instrumentFundSharesService;

    @BeforeEach
    void putTheFundsOnFile() {
        registerIsins(FUND, FUND_WITHOUT_FIGURES, "INFY");
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET asset_type = 'EQUITY', kind = 'EXCHANGE_TRADED_FUND'"
                + " WHERE stock_code IN (?, ?)", FUND, FUND_WITHOUT_FIGURES);
        // The year before the trades', so the latest on or before it is what is read
        instrumentFundSharesService.register(List.of(new InstrumentFundSharesRequest(FUND, "2024-2025", 9_990, 10, 0, 0, 0)));
    }

    @Test
    void tradeV2_whenAFundIsBoughtAndSold_recordsWhatTheSimulatorSays() {
        // Given
        Map<String, Double> simulatedBuy = amounts(json(simulate(simulationOf(FUND, "BUY", 250, "2025-06-10"))));
        Map<String, Double> simulatedSale = amounts(json(simulate(simulationOf(FUND, "SELL", 300, "2025-07-10"))));

        // When
        assertThat(tradeV2(trade(FUND, "DELIVERY", "BUY", 100, 250, "2025-06-10")).getStatusCode().value()).isEqualTo(200);
        double lotCost = json(get("/api/v1/me/portfolio/stocks")).get(0).get("brokerCharges").asDouble();
        assertThat(tradeV2(trade(FUND, "DELIVERY", "SELL", 100, 300, "2025-07-10")).getStatusCode().value()).isEqualTo(200);
        JsonNode sale = recorded("SELL");
        JsonNode buy = recorded("BUY");

        // Then
        assertThat(amounts(buy)).isEqualTo(simulatedBuy).doesNotContainKey("STT");
        assertThat(amounts(sale)).isEqualTo(simulatedSale).containsKey("STT");
        assertMoney(0.0, amounts(sale).get("STT"));
        assertMoney(4.94, buy.get("totalCharges").asDouble());
        assertMoney(4.94, lotCost);
        assertMoney(16.46, sale.get("totalCharges").asDouble());
    }

    @Test
    void tradeV2_whenTheFundsFiguresAreNotRegistered_listsTheSaleAsAGapAndNotThePurchase() {
        // When
        tradeV2(trade(FUND_WITHOUT_FIGURES, "DELIVERY", "BUY", 100, 250, "2025-06-10"));
        tradeV2(trade(FUND_WITHOUT_FIGURES, "DELIVERY", "SELL", 100, 300, "2025-07-10"));

        // Then
        JsonNode gaps = json(get("/api/v1/me/charges/user-charges/gaps"));
        assertThat(gaps.size()).isEqualTo(1);
        assertThat(gaps.get(0).get("event").asString()).isEqualTo("SELL");
        assertThat(gaps.get(0).get("resolution").asString()).isEqualTo("RULE_NOT_PRICED");
    }

    @Test
    void publish_whenACardNamesAKind_closesTheKindsCardAndLeavesTheSharesOpen() {
        // Given
        Map<String, Object> card = new HashMap<>();
        card.put("scheduleCode", "AUDIT_STATUTORY_ETF");
        card.put("assetType", "EQUITY");
        card.put("instrumentKind", "EXCHANGE_TRADED_FUND");
        card.put("segment", "DELIVERY");
        card.put("startDate", "2027-04-01");
        card.put("status", "ACTIVE");
        card.put("rules", List.of(flatBrokerage(5.0)));

        // When
        JsonNode published = json(call(HttpMethod.POST, "/api/v1/admin/charges/charge-schedules", admin(), card));

        // Then
        assertThat(published.get("instrumentKind").asString()).isEqualTo("EXCHANGE_TRADED_FUND");
        assertThat(json(get("/api/v1/me/charges/charge-schedules/STATUTORY_ETF_DELIVERY_2025_04")).get("endDate").asString())
                .isEqualTo("2027-03-31");
        assertThat(json(get("/api/v1/me/charges/charge-schedules/STATUTORY_EQ_DELIVERY_2025_04")).get("endDate").isNull()).isTrue();
    }

    private static Map<String, Object> simulationOf(String stockCode, String event, double price, String date) {
        Map<String, Object> body = simulation("DELIVERY", event, 100, price, date);
        body.put("stockCode", stockCode);
        body.put("exchange", "NSE");
        return body;
    }

    private JsonNode recorded(String event) {
        for (JsonNode row : json(get("/api/v1/me/charges/user-charges")).get("content")) {
            if (event.equals(row.get("event").asString())) {
                return row;
            }
        }
        throw new AssertionError("No charges recorded for a " + event);
    }
}
