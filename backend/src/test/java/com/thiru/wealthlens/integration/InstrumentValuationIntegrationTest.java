package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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

        post(admin, List.of(infy)).statusCode(200).body("created", hasSize(1));
        post(admin, List.of(infy)).statusCode(200).body("skipped", hasSize(1));
        post(admin, List.of(another, quoted("INFY", 1100))).statusCode(400).body("detail", containsString("INFY"));
        post(admin, List.of(another)).statusCode(200).body("created", hasSize(1));
    }

    @Test
    void register_whenTheInstrumentWasNotListed_recordsTheBasisWithoutAPrice() {
        String admin = generateToken(ADMIN, "SUPER_USER");
        Map<String, Object> unlisted = Map.of("stockCode", "NEW", "valuedOn", "2018-01-31", "basis", "NOT_LISTED");

        post(admin, List.of(unlisted)).statusCode(200).body("created[0].basis", org.hamcrest.Matchers.is("NOT_LISTED"));
    }

    @Test
    void register_whenCallerIsNotAnAdministrator_refusesTheRequest() {
        post(generateToken("instrument-values-user@example.com"), List.of(quoted("INFY", 1150))).statusCode(403);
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
        post(admin, List.of(nse, bse, hand)).statusCode(200).body("created", hasSize(3));
        post(admin, List.of(nse, bse)).statusCode(200).body("skipped", hasSize(2));
        post(admin, List.of(badExchange)).statusCode(400).body("detail", containsString("UNKNOWN"));
        post(admin, List.of(futureQuotedOn)).statusCode(400);
    }

    private static Map<String, Object> quoted(String stock, int rupees) {
        return Map.of("stockCode", stock, "valuedOn", "2018-01-31", "basis", "QUOTED_HIGH", "valuePerUnitRupees", rupees);
    }

    private ValidatableResponse post(String token, List<Map<String, Object>> valuations) {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("valuations", valuations)).post(PATH).then();
    }
}
