package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An intraday trade is recorded but makes no lot and sells no lot (W-540j J2): a squared-off pair leaves holdings unchanged and
 * gives the day's profit; an intraday sale with no same-day intraday buy of the key is refused; a delivery lot is never sold by
 * an intraday sale.
 */
class IntradayTradeIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "intraday@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void intraday_whenASquaredOffPairIsRecorded_leavesHoldingsUnchangedAndGivesTheDayProfit() {
        // Given / When — BUY 10 at 100 and SELL 10 at 110, both intraday, on one day
        assertThat(trade("BUY", 10, 100, "2024-05-02").getStatusCode().value()).isEqualTo(200);
        assertThat(trade("SELL", 10, 110, "2024-05-02").getStatusCode().value()).isEqualTo(200);

        // Then — no lot, and the day's intraday profit is (110 − 100) × 10 = 100 on the sell row
        assertThat(lots()).isEmpty();
        JsonNode content = JSON.readTree(transactions().getBody()).get("content");
        JsonNode sell = null;
        for (JsonNode row : content) {
            if (row.get("price").asDouble() == 110.0) {
                sell = row;
            }
        }
        assertThat(sell).isNotNull();
        assertMoney(100.0, sell.get("intradayProfit").asDouble());
    }

    @Test
    void intraday_whenASaleHasNoSameDayBuy_isRefused() {
        // Given — no intraday buy
        // When / Then — the intraday sale is refused by name
        ResponseEntity<String> sold = trade("SELL", 10, 110, "2024-05-02");
        assertThat(sold.getStatusCode().value()).isEqualTo(400);
        assertThat(sold.getBody()).contains("no same-day intraday buy");
        assertThat(lots()).isEmpty();
    }

    @Test
    void intraday_whenASaleExceedsTheDaysBuys_isRefused() {
        // Given — an intraday BUY 10 on the day
        assertThat(trade("BUY", 10, 100, "2024-05-02").getStatusCode().value()).isEqualTo(200);

        // When — an intraday SELL 100, more than the 10 bought
        ResponseEntity<String> sold = trade("SELL", 100, 110, "2024-05-02");

        // Then — refused by name, and nothing sold
        assertThat(sold.getStatusCode().value()).isEqualTo(400);
        assertThat(sold.getBody()).contains("exceeds the day's intraday buys");
        assertThat(lots()).isEmpty();
    }

    @Test
    void intraday_whenADeliveryLotIsHeld_isNotSoldByIt() {
        // Given — 10 delivery held from the day before
        assertThat(trade("BUY", 10, 100, "2024-05-01", null).getStatusCode().value()).isEqualTo(200);

        // When — an intraday pair on the next day
        assertThat(trade("BUY", 10, 100, "2024-05-02").getStatusCode().value()).isEqualTo(200);
        assertThat(trade("SELL", 10, 110, "2024-05-02").getStatusCode().value()).isEqualTo(200);

        // Then — the delivery lot is untouched
        assertThat(lots()).singleElement().satisfies(lot -> {
            assertMoney(10.0, lot.getQuantity());
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2024, 5, 1));
        });
    }

    private ResponseEntity<String> trade(String side, double quantity, double price, String date) {
        return trade(side, quantity, price, date, "INTRADAY");
    }

    private ResponseEntity<String> trade(String side, double quantity, double price, String date, String nature) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(EMAIL));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        if (nature != null) {
            body.put("tradeNature", nature);
        }
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", body);
    }

    private ResponseEntity<String> transactions() {
        return call(HttpMethod.GET, "/api/v1/me/portfolio/transactions", null);
    }

    private ResponseEntity<String> call(HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL));
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private List<AssetEntity> lots() {
        return portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> lot.getQuantity() != 0).toList();
    }
}
