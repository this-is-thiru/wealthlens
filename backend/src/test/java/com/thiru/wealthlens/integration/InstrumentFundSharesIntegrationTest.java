package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A fund's holdings shares per tax year, registered by the owner (W-437a, D-1073), over the real route, database and refusal
 * mapping: written once, a second identical post skipped, a different one refused, a user's token refused.
 */
class InstrumentFundSharesIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "fund-shares-admin@example.com";
    private static final String PATH = "/api/v1/admin/portfolio/instrument-fund-shares";

    private static Map<String, Object> fund(int listedEquityBasisPoints) {
        return Map.of("stockCode", "FLEXI-CAP", "taxYear", "2025-2026", "listedEquityBasisPoints", listedEquityBasisPoints,
                "debtAndMoneyMarketBasisPoints", 300, "exchangeTradedFundUnitsBasisPoints", 0,
                "exchangeTradedFundEquityBasisPoints", 0, "debtFundUnitsBasisPoints", 0);
    }

    private ValidatableResponse post(String token, Map<String, Object> fund) {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("funds", List.of(fund))).post(PATH).then();
    }

    /** RestAssured's GET without a body throws inside its HTTP builder here, so the list is read with the JDK's client. */
    private static String getBody(String token) throws IOException, InterruptedException {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + RestAssured.port + PATH)).header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }

    @Test
    void register_whenPostedTwiceThenChanged_writesOnceSkipsTheRepeatAndRefusesTheChange() throws IOException, InterruptedException {
        // Given
        String admin = generateToken(ADMIN, "SUPER_USER");
        putOnFile("FLEXI-CAP", AssetType.MUTUAL_FUND);

        // When / Then
        JsonPath first = post(admin, fund(9_650)).statusCode(200).extract().jsonPath();
        JsonPath second = post(admin, fund(9_650)).statusCode(200).extract().jsonPath();
        String refusal = post(admin, fund(6_400)).statusCode(400).extract().jsonPath().getString("detail");
        JsonPath listed = new JsonPath(getBody(admin));

        assertThat(first.getList("created", String.class)).containsExactly("FLEXI-CAP 2025-2026");
        assertThat(second.getList("skipped", String.class)).containsExactly("FLEXI-CAP 2025-2026");
        assertThat(refusal).contains("FLEXI-CAP 2025-2026 already holds");
        assertThat(listed.getInt("content[0].listedEquityBasisPoints")).isEqualTo(9_650);
        assertThat(listed.getInt("page.totalElements")).isEqualTo(1);
    }

    @Test
    void register_whenAUsersTokenIsSent_isRefused() {
        // When / Then
        post(generateToken("fund-shares-user@example.com"), fund(9_650)).statusCode(403);
    }

    @Test
    void register_whenAShareIsLeftOut_answers400NamingIt() {
        // When / Then
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("funds", List.of(Map.of("stockCode", "FLEXI-CAP", "taxYear", "2025-2026")))).post(PATH).then()
                .statusCode(400).body("detail", containsString("listedEquityBasisPoints"));
    }
}
