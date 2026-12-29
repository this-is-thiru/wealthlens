package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.testsupport.SettableClock;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Grievance redressal over HTTP and PostgreSQL (W-237b, C1a – C4a), on a clock the test sets. The dates are counted by hand:
 * with {@code response-days: 30} (application-integration-test.yaml), a grievance received at 2027-06-01T10:00Z is to be
 * answered by 2027-07-01T10:00Z (June has 30 days); one received a day later, by 2027-07-02T10:00Z.
 */
class GrievanceIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "user@example.com";
    private static final String OTHER = "other@example.com";
    private static final String OWNER = "owner@example.com";

    @TestConfiguration
    static class SetDay {

        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }

    @Autowired
    private SettableClock clock;

    @BeforeEach
    void theDayOfTheFirstGrievance() {
        clock.set("2027-06-01T10:00:00Z");
    }

    private ResponseSpec raise(String tokenFor, String text) {
        return client.post().uri("/api/v1/me/privacy/grievances").header("Authorization", "Bearer " + generateToken(tokenFor, "USER"))
                .contentType(MediaType.APPLICATION_JSON).body("{\"text\": \"" + text + "\"}").exchange();
    }

    private ResponseSpec answer(String grievanceId, String role, String text) {
        return client.post().uri("/api/v1/admin/privacy/grievances/" + grievanceId + "/answer")
                .header("Authorization", "Bearer " + generateToken(OWNER, role)).contentType(MediaType.APPLICATION_JSON)
                .body("{\"text\": \"" + text + "\"}").exchange();
    }

    private HttpResponse<String> read(String path, String email, String role) throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(serverUrl + path))
                .header("Authorization", "Bearer " + generateToken(email, role)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode json(HttpResponse<String> response) {
        return JsonMapper.builder().build().readTree(response.body());
    }

    @Test
    void raise_whenAUserRaisesAGrievance_answersWithTheDatePromisedAndTheContact() {
        // When / Then
        raise(USER, "My old address is still shown").expectStatus().isEqualTo(201).expectBody().jsonPath("$.email").isEqualTo(USER)
                .jsonPath("$.text").isEqualTo("My old address is still shown")
                .jsonPath("$.receivedAt").isEqualTo("2027-06-01T10:00:00Z").jsonPath("$.respondBy").isEqualTo("2027-07-01T10:00:00Z")
                .jsonPath("$.answer").doesNotExist().jsonPath("$.contact").isEqualTo("privacy@example.com");
    }

    @Test
    void raise_whenAnotherUserRaisesOne_storesItAsTheirsAndNotThisUsers() throws IOException, InterruptedException {
        // When / Then — since W-358c1 the user is the token's (D-855 C4a), so another user's grievance is theirs
        raise(OTHER, "Not mine to raise").expectStatus().isEqualTo(201);
        HttpResponse<String> mine = read("/api/v1/me/privacy/grievances", USER, "USER");
        assertThat(mine.statusCode()).isEqualTo(200);
        assertThat(json(mine).size()).isZero();
    }

    @Test
    void raise_whenThereIsNoToken_isRefused() {
        // When / Then — only the notice is public
        client.post().uri("/api/v1/me/privacy/grievances").contentType(MediaType.APPLICATION_JSON).body("{\"text\": \"anonymous\"}")
                .exchange().expectStatus().isEqualTo(401);
    }

    @Test
    void raise_whenTheTextIsBlank_isABadRequest() {
        // When / Then
        raise(USER, " ").expectStatus().isEqualTo(400);
    }

    @Test
    void unanswered_whenTwoAreOpenAndOneAnswered_listsTheOpenOnesDueSoonestFirst() throws IOException, InterruptedException {
        // Given — received 06-01, 06-02 and 06-03; the first is answered
        String first = JsonPath.read(raise(USER, "first").expectStatus().isEqualTo(201).expectBody(String.class)
                .returnResult().getResponseBody(), "$.id");
        clock.set("2027-06-03T10:00:00Z");
        raise(OTHER, "third").expectStatus().isEqualTo(201);
        clock.set("2027-06-02T10:00:00Z");
        raise(USER, "second").expectStatus().isEqualTo(201);
        answer(first, "SUPER_USER", "Corrected").expectStatus().isEqualTo(200);

        // When / Then
        HttpResponse<String> queue = read("/api/v1/admin/privacy/grievances", OWNER, "SUPER_USER");
        assertThat(queue.statusCode()).isEqualTo(200);
        assertThat(json(queue).findValuesAsString("text")).containsExactly("second", "third");
        assertThat(json(queue).findValuesAsString("respondBy")).containsExactly("2027-07-02T10:00:00Z", "2027-07-03T10:00:00Z");
    }

    @Test
    void answered_whenTwoWereAnswered_listsThemWithTheLatestAnswerFirst() throws IOException, InterruptedException {
        // Given — two answered on different days, one still open
        String first = JsonPath.read(raise(USER, "first").expectBody(String.class).returnResult().getResponseBody(), "$.id");
        String second = JsonPath.read(raise(OTHER, "second").expectBody(String.class).returnResult().getResponseBody(), "$.id");
        raise(USER, "open").expectStatus().isEqualTo(201);
        clock.set("2027-06-05T10:00:00Z");
        answer(second, "SUPER_USER", "Done on the 5th").expectStatus().isEqualTo(200);
        clock.set("2027-06-06T10:00:00Z");
        answer(first, "SUPER_USER", "Done on the 6th").expectStatus().isEqualTo(200);

        // When
        HttpResponse<String> answered = read("/api/v1/admin/privacy/grievances/answered", OWNER, "SUPER_USER");

        // Then
        assertThat(answered.statusCode()).isEqualTo(200);
        JsonNode content = json(answered).get("content");
        assertThat(content.size()).isEqualTo(2);
        assertThat(content.get(0).at("/answer/text").asString()).isEqualTo("Done on the 6th");
        assertThat(content.get(1).get("email").asString()).isEqualTo(OTHER);
        assertThat(read("/api/v1/admin/privacy/grievances/answered", USER, "USER").statusCode()).isEqualTo(403);
    }

    @Test
    void unanswered_whenNotASuperUser_isForbidden() throws IOException, InterruptedException {
        // When / Then
        assertThat(read("/api/v1/admin/privacy/grievances", USER, "USER").statusCode()).isEqualTo(403);
    }

    @Test
    void answer_whenGiven_isReadByItsAuthorWithItsTimeAndASecondAnswerIsRefused() throws IOException, InterruptedException {
        // Given
        String id = JsonPath.read(raise(USER, "Please correct my name").expectStatus().isEqualTo(201).expectBody(String.class)
                .returnResult().getResponseBody(), "$.id");
        clock.set("2027-06-20T09:30:00Z");

        // When
        answer(id, "SUPER_USER", "Corrected on 20 June").expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.answer.text").isEqualTo("Corrected on 20 June")
                .jsonPath("$.answer.answeredAt").isEqualTo("2027-06-20T09:30:00Z")
                .jsonPath("$.contact").isEqualTo("privacy@example.com");

        // Then
        HttpResponse<String> mine = read("/api/v1/me/privacy/grievances", USER, "USER");
        assertThat(mine.statusCode()).isEqualTo(200);
        assertThat(json(mine).get(0).get("answer").get("text").asString()).isEqualTo("Corrected on 20 June");
        assertThat(json(mine).get(0).get("respondBy").asString()).isEqualTo("2027-07-01T10:00:00Z");
        assertThat(json(mine).size()).isOne();
        answer(id, "SUPER_USER", "Again").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("GRIEVANCE_ALREADY_ANSWERED").jsonPath("$.refusal.at").isEqualTo("2027-06-20T09:30:00Z");
        answer("no-such-id", "SUPER_USER", "Hello").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("NO_SUCH_GRIEVANCE");
    }

    @Test
    void answer_whenNotASuperUser_isForbidden() {
        // Given
        String id = JsonPath.read(raise(USER, "Mine").expectStatus().isEqualTo(201).expectBody(String.class)
                .returnResult().getResponseBody(), "$.id");

        // When / Then
        answer(id, "USER", "I answer myself").expectStatus().isEqualTo(403);
    }
}
