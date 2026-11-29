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
 * A bond's facts, registered by the owner (W-437c, D-1088), over the real route, database and refusal mapping: written once, a
 * second identical post skipped, a different one refused, a user's token refused.
 */
class InstrumentBondFactsIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "bond-facts-admin@example.com";
    private static final String PATH = "/api/v1/admin/portfolio/instrument-bond-facts";

    private static Map<String, Object> bond(boolean listed) {
        return Map.of("stockCode", "NHAI-N2", "listed", listed, "marketLinked", false);
    }

    private ValidatableResponse post(String token, Map<String, Object> bond) {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("bonds", List.of(bond))).post(PATH).then();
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
        JsonPath first = post(admin, bond(true)).statusCode(200).extract().jsonPath();
        JsonPath second = post(admin, bond(true)).statusCode(200).extract().jsonPath();
        String refusal = post(admin, bond(false)).statusCode(400).extract().jsonPath().getString("detail");
        JsonPath listed = new JsonPath(getBody(admin));

        assertThat(first.getList("created", String.class)).containsExactly("NHAI-N2");
        assertThat(second.getList("skipped", String.class)).containsExactly("NHAI-N2");
        assertThat(refusal).contains("NHAI-N2 already holds");
        assertThat(listed.getBoolean("content[0].listed")).isTrue();
        assertThat(listed.getInt("page.totalElements")).isEqualTo(1);
    }

    @Test
    void register_whenAUsersTokenIsSent_isRefused() {
        // When / Then
        post(generateToken("bond-facts-user@example.com"), bond(true)).statusCode(403);
    }

    @Test
    void register_whenAFactIsLeftOut_answers400NamingIt() {
        // When / Then
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("bonds", List.of(Map.of("stockCode", "NHAI-N2", "listed", true)))).post(PATH).then()
                .statusCode(400).body("detail", containsString("marketLinked"));
    }
}
