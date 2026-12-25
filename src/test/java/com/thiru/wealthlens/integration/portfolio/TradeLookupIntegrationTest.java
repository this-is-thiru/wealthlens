package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

/** Finding a user's trades and holding entries without a call for each: by several ids (W-668) and by the stock's name (W-669) or any words (W-683). */
class TradeLookupIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String ENTRIES = "/api/v1/me/portfolio/holding-entries";
    private static final String TRADES = "/api/v1/me/portfolio/transactions";

    @BeforeEach
    void recordThreeTrades() {
        registerIsins("INFY", "TCS");
        for (Map<String, Object> body : List.of(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"),
                trade("INFY", "DELIVERY", "SELL", 4, 1100, "2025-07-10"), trade("TCS", "DELIVERY", "BUY", 5, 3000, "2025-08-10"))) {
            body.put("stockName", "INFY".equals(body.get("stockCode")) ? "Infosys Limited" : "Tata Consultancy Services");
            assertThat(tradeV2(body).getStatusCode().value()).isEqualTo(200);
        }
    }

    @Test
    void entries_whenIdsAreNamed_answersThoseNewestFirstAndNothingOfAnotherUsers() {
        // Given
        JsonNode all = json(get(ENTRIES)).get("content");
        String tcs = all.get(0).get("id").asString();
        String bought = all.get(2).get("id").asString();
        String asked = ENTRIES + "?ids=" + bought + ",unknown," + tcs;

        // When
        JsonNode answer = json(get(asked));
        JsonNode theirs = json(call(HttpMethod.GET, asked, generateToken("someone-else@example.com"), null));

        // Then
        assertThat(answer.get("content").valueStream().map(entry -> entry.get("id").asString())).containsExactly(tcs, bought);
        assertThat(answer.get("page").get("totalElements").asInt()).isEqualTo(2);
        assertThat(theirs.get("content").size()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"infosys%20sell, INFY", "2025-08, TCS", "zerodha%20buy, TCS INFY", "tcs%202025-08-10, TCS", "2025-1, ''", "tcs%20sell, ''",
            "inf%25, ''", "%20, TCS INFY INFY"})
    void trades_whenWordsAreSearched_answersThoseHoldingEveryWordNewestFirst(String typed, String expected) {
        // When
        JsonNode answer = json(get(TRADES + "?search=" + typed));

        // Then
        assertThat(answer.get("content").valueStream().map(trade -> trade.get("stockCode").asString()).collect(Collectors.joining(" ")))
                .isEqualTo(expected);
    }

    @Test
    void trades_whenOneOfTwoMatchesIsAsked_countsBothAndNothingOfAnotherUsers() {
        // Given
        String asked = TRADES + "?search=buy&size=1";

        // When
        JsonNode answer = json(get(asked));
        JsonNode theirs = json(call(HttpMethod.GET, asked, generateToken("someone-else@example.com"), null));

        // Then
        assertThat(answer.get("content").size()).isEqualTo(1);
        assertThat(answer.get("page").get("totalElements").asInt()).isEqualTo(2);
        assertThat(theirs.get("page").get("totalElements").asInt()).isZero();
    }

    @Test
    void search_whenPartOfAStocksNameIsTyped_findsItsTrades() {
        // Given
        Map<String, Object> filter = Map.of("filterKey", "stock_name", "operation", "CONTAINS_TEXT", "value", "consultancy");

        // When
        JsonNode answer = json(call(HttpMethod.POST, "/api/v1/me/portfolio/transactions/search", generateToken(EMAIL),
                Map.of("queryFilters", List.of(filter))));

        // Then
        assertThat(answer.get("content").size()).as(answer::toString).isEqualTo(1);
        assertThat(answer.get("content").get(0).get("stockCode").asString()).isEqualTo("TCS");
    }
}
