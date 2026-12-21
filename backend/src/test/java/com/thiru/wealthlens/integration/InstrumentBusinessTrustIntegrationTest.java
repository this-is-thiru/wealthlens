package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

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
 * Business-trust units (REIT / InvIT) registered by the owner (W-600, D-1501), over the real route, database and refusal
 * mapping: written once, repeat skipped, conflict refused, listed, removed, and non-admin tokens refused.
 */
class InstrumentBusinessTrustIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "business-trust-admin@example.com";
    private static final String PATH = "/api/v1/admin/portfolio/instrument-business-trusts";

    private ValidatableResponse post(String token, Map<String, Object> trust) {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("trusts", List.of(trust))).post(PATH).then();
    }

    private static String getBody(String token) throws IOException, InterruptedException {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + RestAssured.port + PATH)).header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }

    private static HttpResponse<String> delete(String token, String stockCode) throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + RestAssured.port + PATH + "/" + stockCode))
                .header("Authorization", "Bearer " + token).DELETE().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void register_whenPostedTwiceChangedListedAndRemoved_followsFundSharesSemanticsAndRemovesCleanly()
            throws IOException, InterruptedException {
        // Given
        String admin = generateToken(ADMIN, "SUPER_USER");
        Map<String, Object> reit = Map.of("stockCode", "EMBASSY", "kind", "REIT");
        Map<String, Object> invit = Map.of("stockCode", "EMBASSY", "kind", "INVIT");

        // When / Then
        JsonPath first = post(admin, reit).statusCode(200).extract().jsonPath();
        JsonPath second = post(admin, reit).statusCode(200).extract().jsonPath();
        String refusal = post(admin, invit).statusCode(400).extract().jsonPath().getString("detail");
        JsonPath listed = new JsonPath(getBody(admin));

        assertThat(first.getList("created", String.class)).containsExactly("EMBASSY");
        assertThat(second.getList("skipped", String.class)).containsExactly("EMBASSY");
        assertThat(refusal).contains("EMBASSY is already registered as REIT");
        assertThat(listed.getString("content[0].stockCode")).isEqualTo("EMBASSY");
        assertThat(listed.getString("content[0].kind")).isEqualTo("REIT");
        assertThat(listed.getInt("page.totalElements")).isEqualTo(1);

        assertThat(delete(admin, "EMBASSY").statusCode()).isEqualTo(204);
        JsonPath afterRemove = new JsonPath(getBody(admin));
        assertThat(afterRemove.getInt("page.totalElements")).isZero();
        HttpResponse<String> missing = delete(admin, "EMBASSY");
        assertThat(missing.statusCode()).isEqualTo(400);
        assertThat(missing.body()).contains("not registered");
    }

    @Test
    void route_whenAUsersTokenIsSent_isRefusedWith403() throws IOException, InterruptedException {
        // Given
        String user = generateToken("business-trust-user@example.com");

        // When / Then
        post(user, Map.of("stockCode", "EMBASSY", "kind", "REIT")).statusCode(403);
        assertThat(delete(user, "EMBASSY").statusCode()).isEqualTo(403);
    }

    @Test
    void register_whenKindIsLeftOut_answers400NamingIt() {
        // When / Then
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("trusts", List.of(Map.of("stockCode", "EMBASSY")))).post(PATH).then()
                .statusCode(400).body("detail", containsString("kind"));
    }
}
