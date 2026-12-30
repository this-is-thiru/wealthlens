package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.privacy.AccountErasureRequest;
import com.thiru.wealthlens.identity.privacy.AccountErasureRequestRepository;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.testsupport.SettableClock;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sign-in hardening (W-358d2, D-884): guessing is limited by address and client, so a guesser is slowed while nobody can lock a person
 * out, and registration no longer tells a stranger whether an address has an account. On a clock the test sets; each case starts on a
 * later day than every case run before it (JUnit does not run them in source order), so no count is ever in a case's future. The per-client limit is the shipped 30 here (the integration profile raises it for the other classes).
 */
@TestPropertySource(properties = "app.auth.sign-in-limit.calls-per-client=30")
class SignInLimitIntegrationTest extends AbstractIntegrationTest {

    private static final String KNOWN = "known@example.com";
    private static final String RIGHT = "right-password-1";
    private static final String LOGIN = "/api/v1/public/auth/login";
    private static final String REGISTER = "/api/v1/public/auth/register";
    private static final AtomicInteger DAYS = new AtomicInteger();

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

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AccountErasureRequestRepository accountErasureRequestRepository;

    @Test
    void login_whenFivePasswordsWereWrong_answers429UntilTheWindowPasses() {
        // Given — five wrong passwords for one address from this client, at one moment
        Instant day = aFreshDay();
        known();
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(login(KNOWN, "wrong").getStatus().value()).isEqualTo(401);
        }

        // When
        EntityExchangeResult<String> sixth = login(KNOWN, "wrong");
        EntityExchangeResult<String> rightButBlocked = login(KNOWN, RIGHT);
        clock.set(day.plus(Duration.ofMinutes(15)).toString());
        EntityExchangeResult<String> afterTheWindow = login(KNOWN, RIGHT);

        // Then — refused until 15 minutes after the first failure, even with the right password
        assertThat(sixth.getStatus().value()).isEqualTo(429);
        assertThat(sixth.getResponseHeaders().getFirst("Retry-After")).isEqualTo("900");
        assertThat(rightButBlocked.getStatus().value()).isEqualTo(429);
        assertThat(afterTheWindow.getStatus().value()).isEqualTo(200);
    }

    @Test
    void login_whenAnotherAddressFailedFiveTimes_stillSignsThisOneIn() {
        // Given — someone guessing at another address cannot lock this one out
        aFreshDay();
        known();
        for (int attempt = 0; attempt < 5; attempt++) {
            login("other@example.com", "wrong");
        }

        // When / Then
        assertThat(login(KNOWN, RIGHT).getStatus().value()).isEqualTo(200);
    }

    @Test
    void login_whenSignedInAfterFailures_startsCountingAgain() {
        // Given — four failures, a sign-in, four more
        aFreshDay();
        known();
        for (int attempt = 0; attempt < 4; attempt++) {
            login(KNOWN, "wrong");
        }
        assertThat(login(KNOWN, RIGHT).getStatus().value()).isEqualTo(200);
        for (int attempt = 0; attempt < 4; attempt++) {
            login(KNOWN, "wrong");
        }

        // When / Then — the success cleared the first four, so a fifth wrong password is still only wrong
        assertThat(login(KNOWN, "wrong").getStatus().value()).isEqualTo(401);
    }

    @Test
    void authRoutes_whenOneClientCallsThirtyOneTimes_answers429() {
        // Given
        aFreshDay();
        for (int call = 0; call < 30; call++) {
            assertThat(refresh().getStatus().value()).isEqualTo(401);
        }

        // When
        EntityExchangeResult<String> thirtyFirst = refresh();

        // Then
        assertThat(thirtyFirst.getStatus().value()).isEqualTo(429);
        assertThat(thirtyFirst.getResponseHeaders().getFirst("Retry-After")).isEqualTo("900");
    }

    @Test
    void register_whenTheAddressIsTaken_answersWithoutNamingIt() throws IOException, InterruptedException {
        // Given
        aFreshDay();
        known();

        // When
        EntityExchangeResult<String> answer = register(KNOWN, version());

        // Then
        assertThat(answer.getStatus().value()).isEqualTo(400);
        assertThat(JsonPath.<String>read(answer.getResponseBody(), "$.detail")).isEqualTo("This email cannot be registered").doesNotContain(KNOWN);
        assertThat(JsonPath.<String>read(answer.getResponseBody(), "$.refusal.reason")).isEqualTo("EMAIL_NOT_ACCEPTED");
    }

    @Test
    void register_whenTheAddressIsHeldForErasure_answersAsWhenTaken() throws IOException, InterruptedException {
        // Given — the login already gone, the erasure not yet recorded done (W-237d)
        aFreshDay();
        AccountErasureRequest held = new AccountErasureRequest();
        held.setEmail("held@example.com");
        held.setRequestedAt(LocalDateTime.parse("2027-01-01T08:00:00"));
        accountErasureRequestRepository.save(held);

        // When
        EntityExchangeResult<String> answer = register("held@example.com", version());

        // Then — no word of an erasure
        assertThat(answer.getStatus().value()).isEqualTo(400);
        assertThat(JsonPath.<String>read(answer.getResponseBody(), "$.detail")).isEqualTo("This email cannot be registered");
        assertThat(JsonPath.<String>read(answer.getResponseBody(), "$.refusal.reason")).isEqualTo("EMAIL_NOT_ACCEPTED");
    }

    @Test
    void register_whenTheVersionIsWrong_saysSoBeforeLookingAtTheAddress() {
        // Given — a taken address and a wrong notice version
        aFreshDay();
        known();

        // When
        EntityExchangeResult<String> answer = register(KNOWN, "not-the-version");

        // Then — the same answer a free address gets, so the version check reveals nothing
        assertThat(answer.getStatus().value()).isEqualTo(400);
        assertThat(JsonPath.<String>read(answer.getResponseBody(), "$.detail")).contains("privacy notice").doesNotContain("cannot be registered");
        assertThat(JsonPath.<String>read(answer.getResponseBody(), "$.refusal.reason")).isEqualTo("PRIVACY_NOTICE_CHANGED");
    }

    private Instant aFreshDay() {
        Instant day = Instant.parse("2027-01-01T08:00:00Z").plus(Duration.ofDays(DAYS.incrementAndGet()));
        clock.set(day.toString());
        return day;
    }

    private void known() {
        UserDetail user = new UserDetail();
        user.setEmail(KNOWN);
        user.setPassword(passwordEncoder.encode(RIGHT));
        user.setRoles("USER");
        saveLogin(user);
    }

    private static EntityExchangeResult<String> login(String email, String password) {
        return post(LOGIN, "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private static EntityExchangeResult<String> refresh() {
        return post("/api/v1/public/auth/token/refresh", "{\"refresh_token\":\"not-a-token\"}");
    }

    private static EntityExchangeResult<String> register(String email, String noticeVersion) {
        return post(REGISTER,
                "{\"email\":\"" + email + "\",\"password\":\"p-long-password-1\",\"privacyNoticeVersion\":\"" + noticeVersion + "\"}");
    }

    private static EntityExchangeResult<String> post(String path, String json) {
        return client.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(json).exchange().returnResult(String.class);
    }

    private static String version() throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String body = client.send(HttpRequest.newBuilder(URI.create(serverUrl + "/api/v1/public/privacy/rights"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString()).body();
            return JsonMapper.builder().build().readTree(body).get("version").asString();
        }
    }
}
