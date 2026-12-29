package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

class InstrumentValuationIntegrationTest extends AbstractIntegrationTest {

    private static final String PATH = "/api/v1/admin/portfolio/instrument-valuations";
    private static final String ADMIN = "instrument-values-admin@example.com";

    @BeforeEach
    void setUp() {
        Stream.of("INFY", "OTHER", "NEW").forEach(stock -> putOnFile(stock, AssetType.EQUITY));
    }

    @Test
    void register_whenAnObservationRepeatsOrConflicts_skipsTheRepeatAndRefusesTheListOnConflict() {
        String admin = generateToken(ADMIN, "SUPER_USER");
        Map<String, Object> infy = quoted("INFY", 1150);
        Map<String, Object> another = quoted("OTHER", 200);

        post(admin, List.of(infy)).expectStatus().isEqualTo(200).expectBody().jsonPath("$.created.length()").isEqualTo(1);
        post(admin, List.of(infy)).expectStatus().isEqualTo(200).expectBody().jsonPath("$.skipped.length()").isEqualTo(1);
        post(admin, List.of(another, quoted("INFY", 1100))).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("INFY"));
        post(admin, List.of(another)).expectStatus().isEqualTo(200).expectBody().jsonPath("$.created.length()").isEqualTo(1);
    }

    @Test
    void register_whenTheInstrumentWasNotListed_recordsTheBasisWithoutAPrice() {
        String admin = generateToken(ADMIN, "SUPER_USER");
        Map<String, Object> unlisted = Map.of("stockCode", "NEW", "valuedOn", "2018-01-31", "basis", "NOT_LISTED");

        post(admin, List.of(unlisted)).expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.created[0].basis").isEqualTo("NOT_LISTED");
    }

    @Test
    void register_whenCallerIsNotAnAdministrator_refusesTheRequest() {
        post(generateToken("instrument-values-user@example.com"), List.of(quoted("INFY", 1150))).expectStatus().isEqualTo(403);
    }

    @Test
    void register_whenExchangeObservationsArePosted_keysByExchangeAndValidatesExchangeAndQuotedOn() {
        // Given
        String admin = generateToken(ADMIN, "SUPER_USER");
        Map<String, Object> nse = Map.of("stockCode", "INFY", "valuedOn", "2018-01-31", "basis", "QUOTED_HIGH",
                "valuePerUnitRupees", 1166.6, "exchange", "NSE", "quotedOn", "2018-01-31");
        Map<String, Object> bse = Map.of("stockCode", "INFY", "valuedOn", "2018-01-31", "basis", "QUOTED_HIGH",
                "valuePerUnitRupees", 1166.0, "exchange", "BSE", "quotedOn", "2018-01-31");
        Map<String, Object> hand = quoted("INFY", 1150);
        Map<String, Object> badExchange = Map.of("stockCode", "INFY", "valuedOn", "2018-01-31", "basis", "QUOTED_HIGH",
                "valuePerUnitRupees", 1166.0, "exchange", "UNKNOWN");
        Map<String, Object> futureQuotedOn = Map.of("stockCode", "INFY", "valuedOn", "2018-01-31", "basis", "QUOTED_HIGH",
                "valuePerUnitRupees", 1166.0, "exchange", "NSE", "quotedOn", "2018-02-01");

        // When / Then
        post(admin, List.of(nse, bse, hand)).expectStatus().isEqualTo(200).expectBody().jsonPath("$.created.length()").isEqualTo(3);
        post(admin, List.of(nse, bse)).expectStatus().isEqualTo(200).expectBody().jsonPath("$.skipped.length()").isEqualTo(2);
        post(admin, List.of(badExchange)).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("UNKNOWN"));
        post(admin, List.of(futureQuotedOn)).expectStatus().isEqualTo(400);
    }

    @Test
    void valuations_whenSeveralAreOnFile_listsThemByStockAPageAtATime() {
        // Given
        String admin = generateToken(ADMIN, "SUPER_USER");
        post(admin, List.of(quoted("OTHER", 200), quoted("INFY", 1150))).expectStatus().isEqualTo(200);

        // When / Then
        client.get().uri(PATH + "?size=1").header("Authorization", "Bearer " + admin).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.page.totalElements").isEqualTo(2)
                .jsonPath("$.content.length()").isEqualTo(1)
                .jsonPath("$.content[0].stockCode").isEqualTo("INFY")
                .jsonPath("$.content[0].valuedOn").isEqualTo("2018-01-31")
                .jsonPath("$.content[0].valuePerUnitRupees").isEqualTo(1150.0);
    }

    private static Map<String, Object> quoted(String stock, int rupees) {
        return Map.of("stockCode", stock, "valuedOn", "2018-01-31", "basis", "QUOTED_HIGH", "valuePerUnitRupees", rupees);
    }

    private ResponseSpec post(String token, List<Map<String, Object>> valuations) {
        return client.post().uri(PATH).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("valuations", valuations)).exchange();
    }

    /** W-881: the last four are refused while the body is read, before it reaches the service. */
    @Test
    void register_whenAValueIsAtFault_givesTheReasonTheStockAndTheDay() {
        // Given
        post(generateToken(ADMIN, "SUPER_USER"), List.of(quoted("INFY", 1150))).expectStatus().isEqualTo(200);

        // When / Then
        refused("ANOTHER_ON_FILE", quoted("INFY", 1100));
        refused("LISTED_TWICE", quoted("INFY", 1150), quoted("INFY", 1150));
        refused("EXCHANGE_NOT_ACCEPTED", changed("exchange", "UNKNOWN"));
        refused("VALUE_NOT_EXPECTED", changed("basis", "NOT_LISTED"));
        refused("VALUE_NOT_ABOVE_ZERO", quoted("INFY", 0));
        refused("QUOTED_TOO_LATE", changed("quotedOn", "2018-02-01"));
        refused("VALUE_NEEDED", Map.of("stockCode", "INFY", "valuedOn", "2018-01-31", "basis", "NAV"));
    }

    @SafeVarargs
    private void refused(String reason, Map<String, Object>... valuations) {
        post(generateToken(ADMIN, "SUPER_USER"), List.of(valuations)).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo(reason)
                .jsonPath("$.refusal.stockCode").isEqualTo("INFY")
                .jsonPath("$.refusal.valuedOn").isEqualTo("2018-01-31");
    }

    private static Map<String, Object> changed(String field, String value) {
        Map<String, Object> valuation = new HashMap<>(quoted("INFY", 1150));
        valuation.put(field, value);
        return valuation;
    }
}
