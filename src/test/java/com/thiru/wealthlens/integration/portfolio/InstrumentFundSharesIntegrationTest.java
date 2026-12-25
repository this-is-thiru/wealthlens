package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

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

    private ResponseSpec post(String token, Map<String, Object> fund) {
        return client.post().uri(PATH).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("funds", List.of(fund))).exchange();
    }

    private static String getBody(String token) throws IOException, InterruptedException {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create(serverUrl + PATH)).header("Authorization", "Bearer " + token).GET().build(),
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
        DocumentContext first = JsonPath.parse(post(admin, fund(9_650)).expectStatus().isEqualTo(200).expectBody(String.class)
                .returnResult().getResponseBody());
        DocumentContext second = JsonPath.parse(post(admin, fund(9_650)).expectStatus().isEqualTo(200).expectBody(String.class)
                .returnResult().getResponseBody());
        String refusal = JsonPath.read(post(admin, fund(6_400)).expectStatus().isEqualTo(400).expectBody(String.class)
                .returnResult().getResponseBody(), "$.detail");
        DocumentContext listed = JsonPath.parse(getBody(admin));

        assertThat(first.<List<Object>>read("$.created")).containsExactly("FLEXI-CAP 2025-2026");
        assertThat(second.<List<Object>>read("$.skipped")).containsExactly("FLEXI-CAP 2025-2026");
        assertThat(refusal).contains("FLEXI-CAP 2025-2026 already holds");
        assertThat(listed.read("$.content[0].listedEquityBasisPoints", Integer.class)).isEqualTo(9_650);
        assertThat(listed.read("$.page.totalElements", Integer.class)).isEqualTo(1);
    }

    @Test
    void register_whenAUsersTokenIsSent_isRefused() {
        // When / Then
        post(generateToken("fund-shares-user@example.com"), fund(9_650)).expectStatus().isEqualTo(403);
    }

    @Test
    void register_whenAShareIsLeftOut_answers400NamingIt() {
        // When / Then
        client.post().uri(PATH).header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("funds", List.of(Map.of("stockCode", "FLEXI-CAP", "taxYear", "2025-2026")))).exchange()
                .expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("listedEquityBasisPoints"));
    }
}
