package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.testsupport.SettableClock;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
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
 * Breach intimation over HTTP and PostgreSQL (W-237c, C1a – C4a), on a clock the test sets. Times counted by hand: aware at
 * 2027-06-10T08:00Z with {@code board-report-hours: 72} (application-integration-test.yaml) → the Board's report is due
 * 2027-06-13T08:00Z (three days of 24 hours); the notice is posted at 2027-06-10T09:00Z.
 */
class BreachNoticeIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "owner@example.com";
    private static final String ANU = "anu@example.com";
    private static final String BALA = "bala@example.com";
    private static final String CHITRA = "chitra@example.com";
    private static final String TEXT = """
            {"description": "On 9 June a backup was readable without a password for six hours",
             "consequences": "Your email and holdings may have been seen",
             "mitigation": "The backup is closed and its key replaced",
             "safetyMeasures": "Watch for messages asking for your password"}""";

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
    void threeRegisteredUsersOnTheDayOfPosting() {
        for (String email : new String[] {CHITRA, ANU, BALA}) {
            UserDetail user = new UserDetail();
            user.setEmail(email);
            user.setRoles("USER");
            saveLogin(user);
        }
        clock.set("2027-06-10T09:00:00Z");
    }

    private ResponseSpec superUser(String path, String body) {
        return client.post().uri("/api/v1/admin/privacy/breach-notices" + path)
                .header("Authorization", "Bearer " + generateToken(OWNER, "SUPER_USER")).contentType(MediaType.APPLICATION_JSON)
                .body(body).exchange();
    }

    private String postedToEveryone() {
        return JsonPath.read(superUser("", "{\"text\": " + TEXT + ", \"becameAwareAt\": \"2027-06-10T08:00:00\","
                + " \"scope\": \"EVERY_REGISTERED_USER\"}")
                .expectStatus().isEqualTo(201).expectBody(String.class).returnResult().getResponseBody(), "$.id");
    }

    private HttpResponse<String> read(String path, String email, String role) throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(serverUrl + "/api/v1/admin/privacy/breach-notices" + path))
                .header("Authorization", "Bearer " + generateToken(email, role)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> readOwn(String email) throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(serverUrl + "/api/v1/me/privacy/breach-notices"))
                .header("Authorization", "Bearer " + generateToken(email)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode json(HttpResponse<String> response) {
        return JsonMapper.builder().build().readTree(response.body());
    }

    @Test
    void post_whenEveryRegisteredUserIsAffected_reachesEachAndDatesTheBoardsReport() {
        // When / Then
        superUser("", "{\"text\": " + TEXT + ", \"becameAwareAt\": \"2027-06-10T08:00:00\","
                + " \"scope\": \"EVERY_REGISTERED_USER\"}")
                .expectStatus().isEqualTo(201).expectBody().jsonPath("$.affected").isEqualTo(List.of(ANU, BALA, CHITRA))
                .jsonPath("$.postedAt").isEqualTo("2027-06-10T09:00:00Z")
                .jsonPath("$.board.reportDueAt").isEqualTo("2027-06-13T08:00:00Z").jsonPath("$.board.firstIntimatedAt").doesNotExist()
                .jsonPath("$.board.reportSentAt").doesNotExist();
    }

    @Test
    void post_whenListed_reachesOnlyThoseNamed() {
        // When / Then
        superUser("", "{\"text\": " + TEXT + ", \"becameAwareAt\": \"2027-06-10T08:00:00\", \"scope\": \"LISTED\","
                + " \"emails\": [\"" + BALA + "\", \"" + BALA + "\"]}")
                .expectStatus().isEqualTo(201).expectBody().jsonPath("$.affected").isEqualTo(List.of(BALA));
    }

    @Test
    void post_whenAPartOfRuleSevenOneIsMissing_isABadRequest() {
        // When / Then
        superUser("", "{\"text\": {\"description\": \"a\", \"consequences\": \"b\", \"mitigation\": \"c\"},"
                + " \"becameAwareAt\": \"2027-06-10T08:00:00\", \"scope\": \"EVERY_REGISTERED_USER\"}")
                .expectStatus().isEqualTo(400);
    }

    @Test
    void post_whenAwarenessIsInTheFuture_isABadRequest() {
        // When / Then — the clock reads 09:00
        superUser("", "{\"text\": " + TEXT + ", \"becameAwareAt\": \"2027-06-10T09:00:01\","
                + " \"scope\": \"EVERY_REGISTERED_USER\"}")
                .expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("BREACH_TIME_IN_FUTURE");
    }

    @Test
    void post_whenNobodyIsNamed_isRefusedWithItsReason() {
        // When / Then
        superUser("", "{\"text\": " + TEXT + ", \"becameAwareAt\": \"2027-06-10T08:00:00\", \"scope\": \"LISTED\", \"emails\": []}")
                .expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("NOBODY_AFFECTED");
    }

    @Test
    void boardIntimated_whenTheBreachIsNotOnFile_isRefusedWithItsReason() {
        // When / Then
        superUser("/no-such-id/board-intimated", "").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("NO_SUCH_BREACH");
    }

    @Test
    void post_whenNotASuperUser_isForbidden() {
        // When / Then
        client.post().uri("/api/v1/admin/privacy/breach-notices").header("Authorization", "Bearer " + generateToken(ANU))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"text\": " + TEXT + ", \"becameAwareAt\": \"2027-06-10T08:00:00\", \"scope\": \"LISTED\"," + " \"emails\": [\"" + ANU + "\"]}")
                .exchange().expectStatus().isEqualTo(403);
    }

    @Test
    void noticesFor_whenAnAffectedUserReads_showsTheNoticeWithTheContactAndRecordsTheRead()
            throws IOException, InterruptedException {
        // Given
        String id = postedToEveryone();
        clock.set("2027-06-10T12:00:00Z");

        // When
        HttpResponse<String> mine = readOwn(ANU);

        // Then — r.7(1)(a) – (e)
        assertThat(mine.statusCode()).isEqualTo(200);
        JsonNode notice = json(mine).get(0);
        assertThat(notice.get("id").asString()).isEqualTo(id);
        assertThat(notice.get("text").get("safetyMeasures").asString()).isEqualTo("Watch for messages asking for your password");
        assertThat(notice.get("contact").asString()).isEqualTo("privacy@example.com");
        JsonNode lines = json(read("/" + id + "/report", OWNER, "SUPER_USER")).get("intimations");
        assertThat(lines.get(0).get("email").asString()).isEqualTo(ANU);
        assertThat(lines.get(0).get("readAt").asString()).isEqualTo("2027-06-10T12:00:00Z");
        assertThat(lines.get(1).get("readAt").isNull()).isTrue();
        assertThat(lines.get(2).get("readAt").isNull()).isTrue();
    }

    @Test
    void posted_whenSeveralWere_listsTheLatestFirstWithACountAndNoAddress() throws IOException, InterruptedException {
        // Given
        String everyone = postedToEveryone();
        clock.set("2027-06-11T09:00:00Z");
        superUser("", "{\"text\": " + TEXT + ", \"becameAwareAt\": \"2027-06-11T08:00:00\", \"scope\": \"LISTED\","
                + " \"emails\": [\"" + BALA + "\"]}").expectStatus().isEqualTo(201);
        superUser("/" + everyone + "/board-intimated", "").expectStatus().isEqualTo(200);

        // When
        HttpResponse<String> listed = read("", OWNER, "SUPER_USER");

        // Then
        assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
        JsonNode rows = json(listed).get("content");
        assertThat(rows.size()).isEqualTo(2);
        assertThat(rows.get(0).get("scope").asString()).isEqualTo("LISTED");
        assertThat(rows.get(0).get("affectedCount").asInt()).isEqualTo(1);
        assertThat(rows.get(1).get("id").asString()).isEqualTo(everyone);
        assertThat(rows.get(1).get("affectedCount").asInt()).isEqualTo(3);
        assertThat(rows.get(1).get("board").get("firstIntimatedAt").asString()).isEqualTo("2027-06-11T09:00:00Z");
        assertThat(listed.body()).doesNotContain(ANU, BALA, CHITRA);
        assertThat(read("", ANU, "USER").statusCode()).isEqualTo(403);
    }

    @Test
    void report_whenAUserAsks_isRefused() throws IOException, InterruptedException {
        // Given — since W-358c1 a user reads only their own notices (/me, D-855 C4a); the owner's report is an admin route
        String id = postedToEveryone();

        // When / Then
        assertThat(read("/" + id + "/report", BALA, "USER").statusCode()).isEqualTo(403);
    }

    @Test
    void emailed_whenRecordedTwice_keepsTheFirstTimeAndRefusesAnUnaffectedUser() {
        // Given
        String id = postedToEveryone();
        clock.set("2027-06-10T13:00:00Z");
        superUser("/" + id + "/emailed", "{\"emails\": [\"" + BALA + "\"]}").expectStatus().isEqualTo(200);
        clock.set("2027-06-10T14:00:00Z");

        // When / Then
        superUser("/" + id + "/emailed", "{\"emails\": [\"" + BALA + "\"]}").expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.intimations[*].emailedAt").isEqualTo(Arrays.asList(null, "2027-06-10T13:00:00Z", null));
        superUser("/" + id + "/emailed", "{\"emails\": [\"nobody@example.com\"]}").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("NOT_AFFECTED")
                .jsonPath("$.refusal.emails").isEqualTo(List.of("nobody@example.com"));
    }

    @Test
    void boardSteps_whenRecorded_carryTheirTimesAnExtensionMovesTheDueTimeAndNoneRepeats() {
        // Given
        String id = postedToEveryone();
        clock.set("2027-06-10T10:00:00Z");

        // When / Then
        superUser("/" + id + "/board-intimated", "").expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.board.firstIntimatedAt").isEqualTo("2027-06-10T10:00:00Z");
        superUser("/" + id + "/board-intimated", "").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("BOARD_STEP_ALREADY_RECORDED").jsonPath("$.refusal.at").isEqualTo("2027-06-10T10:00:00Z");
        superUser("/" + id + "/board-extension", "{\"reportDueAt\": \"2027-06-12T08:00:00\", \"reference\": \"DPB-1\"}")
                .expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("REPORT_TIME_NOT_LATER").jsonPath("$.refusal.at").isEqualTo("2027-06-13T08:00:00Z");
        superUser("/" + id + "/board-extension", "{\"reportDueAt\": \"2027-06-16T08:00:00\", \"reference\": \"DPB-1\"}")
                .expectStatus().isEqualTo(200).expectBody().jsonPath("$.board.reportDueAt").isEqualTo("2027-06-16T08:00:00Z")
                .jsonPath("$.board.extensionReference").isEqualTo("DPB-1");
        clock.set("2027-06-15T17:30:00Z");
        superUser("/" + id + "/board-report-sent", "").expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.board.reportSentAt").isEqualTo("2027-06-15T17:30:00Z");
        superUser("/" + id + "/board-report-sent", "").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("BOARD_STEP_ALREADY_RECORDED").jsonPath("$.refusal.at").isEqualTo("2027-06-15T17:30:00Z");
    }
}
