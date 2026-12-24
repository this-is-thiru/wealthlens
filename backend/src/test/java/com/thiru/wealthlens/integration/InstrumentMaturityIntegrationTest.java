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
 * An instrument's maturity, registered by the owner (W-540q12, D-1628), over the real route, database and refusal mapping: written
 * once, a second identical post skipped, a different one refused, a user's token refused.
 */
class InstrumentMaturityIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "maturity-admin@example.com";
    private static final String PATH = "/api/v1/admin/portfolio/instrument-maturities";

    private static Map<String, Object> maturity(String maturesOn) {
        return Map.of("stockCode", "SGB-1", "maturesOn", maturesOn);
    }

    private ValidatableResponse post(String token, Map<String, Object> maturity) {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("maturities", List.of(maturity))).post(PATH).then();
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

        // When / Then
        JsonPath first = post(admin, maturity("2032-02-28")).statusCode(200).extract().jsonPath();
        JsonPath second = post(admin, maturity("2032-02-28")).statusCode(200).extract().jsonPath();
        String refusal = post(admin, maturity("2032-03-01")).statusCode(400).extract().jsonPath().getString("detail");
        JsonPath listed = new JsonPath(getBody(admin));

        assertThat(first.getList("created", String.class)).containsExactly("SGB-1");
        assertThat(second.getList("skipped", String.class)).containsExactly("SGB-1");
        assertThat(refusal).contains("SGB-1 is already registered");
        assertThat(listed.getString("content[0].maturesOn")).isEqualTo("2032-02-28");
        assertThat(listed.getInt("page.totalElements")).isEqualTo(1);
    }

    @Test
    void register_whenAUsersTokenIsSent_isRefused() {
        // When / Then
        post(generateToken("maturity-user@example.com"), maturity("2032-02-28")).statusCode(403);
    }

    @Test
    void register_whenTheDayIsLeftOut_answers400NamingIt() {
        // When / Then
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("maturities", List.of(Map.of("stockCode", "SGB-1")))).post(PATH).then()
                .statusCode(400).body("detail", containsString("maturesOn"));
    }
}
