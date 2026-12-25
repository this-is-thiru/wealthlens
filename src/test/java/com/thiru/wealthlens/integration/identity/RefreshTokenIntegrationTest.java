package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.identity.auth.dto.LoginRequest;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.auth.service.LoginErasure;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.EntityExchangeResult;

/**
 * Refresh tokens (W-358b, D-853 C3a; ported to PostgreSQL in W-337c1, D-941): a 15-minute access token and a refresh token
 * that is rotated on each use, stored only as a hash, refused when used twice (and then its whole family is), and ended by
 * logout, a password change, a hold and erasure.
 */
class RefreshTokenIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "refresher@example.com";
    private static final String PASSWORD = "password123";

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginErasure loginErasure;

    private void registered(String roles) {
        UserDetail user = new UserDetail();
        user.setEmail(EMAIL);
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setRoles(roles);
        saveLogin(user);
    }

    private EntityExchangeResult<String> login() {
        LoginRequest request = new LoginRequest();
        request.setEmail(EMAIL);
        request.setPassword(PASSWORD);
        return client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON).body(request).exchange()
                .returnResult(String.class);
    }

    private static String body(String refreshToken) {
        return "{\"refresh_token\":\"" + refreshToken + "\"}";
    }

    private EntityExchangeResult<String> refresh(String refreshToken) {
        return client.post().uri("/api/v1/public/auth/token/refresh").contentType(MediaType.APPLICATION_JSON).body(body(refreshToken))
                .exchange().returnResult(String.class);
    }

    private static String field(EntityExchangeResult<String> answer, String name) {
        return JsonPath.read(answer.getResponseBody(), "$." + name);
    }

    private static int transactions(String accessToken) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
                + "/api/v1/me/portfolio/transactions")).header("Authorization", "Bearer " + accessToken).GET().build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static String part(String jwt, int index) {
        return new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[index]), StandardCharsets.UTF_8);
    }

    private List<Map<String, Object>> storedRefreshTokens() {
        return new JdbcTemplate(postgresDataSource).queryForList("SELECT * FROM identity.refresh_tokens ORDER BY issued_at ASC");
    }

    @Test
    void login_whenSignedIn_returnsAFifteenMinuteAccessTokenWithAKeyIdAndARefreshToken() {
        // Given
        registered("USER");

        // When
        EntityExchangeResult<String> signedIn = login();

        // Then — 15 minutes = 900 seconds (C3a)
        assertThat(signedIn.getStatus().value()).isEqualTo(200);
        assertThat(JsonPath.<Integer>read(signedIn.getResponseBody(), "$.expires_in")).isEqualTo(900);
        assertThat(field(signedIn, "refresh_token")).isNotBlank();
        assertThat(part(field(signedIn, "access_token"), 0)).contains("\"kid\"").contains("\"HS256\"");
    }

    @Test
    void refresh_whenTheTokenIsCurrent_returnsANewPairWhoseAccessTokenWorks() throws Exception {
        // Given
        registered("USER");
        String first = field(login(), "refresh_token");

        // When
        EntityExchangeResult<String> refreshed = refresh(first);

        // Then
        assertThat(refreshed.getStatus().value()).isEqualTo(200);
        assertThat(field(refreshed, "refresh_token")).isNotBlank().isNotEqualTo(first);
        assertThat(JsonPath.<Integer>read(refreshed.getResponseBody(), "$.expires_in")).isEqualTo(900);
        assertThat(field(refreshed, "token_type")).isEqualTo("Bearer");
        assertThat(transactions(field(refreshed, "access_token"))).isEqualTo(200);
    }

    @Test
    void refresh_whenAnExpiredAccessTokenIsSentAlong_stillRefreshes() {
        // Given — a client sends its old access token with every call, the refresh included
        registered("USER");
        String first = field(login(), "refresh_token");

        // When
        int status = client.post().uri("/api/v1/public/auth/token/refresh")
                .header("Authorization", "Bearer " + generateExpiredToken(EMAIL, "USER")).contentType(MediaType.APPLICATION_JSON)
                .body(body(first)).exchange().returnResult().getStatus().value();

        // Then
        assertThat(status).isEqualTo(200);
    }

    @Test
    void refresh_whenATokenIsUsedTwice_refusesItAndEveryTokenOfItsFamily() {
        // Given
        registered("USER");
        String first = field(login(), "refresh_token");
        EntityExchangeResult<String> rotated = refresh(first);
        assertThat(rotated.getStatus().value()).isEqualTo(200);
        String second = field(rotated, "refresh_token");

        // When — the first is presented again, as a thief holding a copy would
        int reused = refresh(first).getStatus().value();

        // Then — the rightful holder's newer token is ended with it
        assertThat(reused).isEqualTo(401);
        assertThat(refresh(second).getStatus().value()).isEqualTo(401);
    }

    @Test
    void refresh_whenRotated_keepsTheExpiryOfTheSignIn() {
        // Given
        registered("USER");
        String first = field(login(), "refresh_token");

        // When
        refresh(first);

        // Then — 14 days from the sign-in, the same on both; a refresh never extends it (a password sign-in at least every 14 days)
        List<Map<String, Object>> stored = storedRefreshTokens();
        assertThat(stored).hasSize(2);
        Instant issued = ((Timestamp) stored.get(0).get("issued_at")).toInstant();
        assertThat(stored).allSatisfy(token -> assertThat(((Timestamp) token.get("expires_at")).toInstant())
                .isEqualTo(issued.plus(Duration.ofDays(14))));
    }

    @Test
    void refresh_whenPastItsExpiry_refuses() {
        // Given
        registered("USER");
        String first = field(login(), "refresh_token");
        assertThat(storedRefreshTokens()).hasSize(1);
        new JdbcTemplate(postgresDataSource).update("UPDATE identity.refresh_tokens SET expires_at = ?",
                Timestamp.from(Instant.now().minusSeconds(1)));

        // When / Then
        assertThat(refresh(first).getStatus().value()).isEqualTo(401);
    }

    @Test
    void refresh_whenTheRoleChanged_carriesTheCurrentRole() {
        // Given
        registered("USER");
        String first = field(login(), "refresh_token");
        UserDetail login = storedLogin(EMAIL);
        login.setRoles("SUPER_USER");
        saveLogin(login);

        // When
        String access = field(refresh(first), "access_token");

        // Then
        assertThat(part(access, 1)).contains("\"ROLE_SUPER_USER\"").doesNotContain("\"ROLE_USER\"");
    }

    @Test
    void refresh_whenStored_keepsOnlyAHashAndThePlainEmail() {
        // Given
        registered("USER");

        // When
        String first = field(login(), "refresh_token");

        // Then
        List<Map<String, Object>> stored = storedRefreshTokens();
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).toString()).doesNotContain(first);
        assertThat(stored.get(0).get("email")).isEqualTo(EMAIL); // plain since W-428a (D-1036)
    }

    @Test
    void logout_whenGivenARefreshToken_endsItsFamily() {
        // Given
        registered("USER");
        String first = field(login(), "refresh_token");

        // When
        int status = client.post().uri("/api/v1/public/auth/logout").contentType(MediaType.APPLICATION_JSON).body(body(first)).exchange()
                .returnResult().getStatus().value();

        // Then
        assertThat(status).isEqualTo(204);
        assertThat(refresh(first).getStatus().value()).isEqualTo(401);
    }

    @Test
    void changePassword_whenDone_endsEveryRefreshToken() throws IOException, InterruptedException {
        // Given
        registered("USER");
        EntityExchangeResult<String> signedIn = login();
        String body = "{\"password\":\"" + PASSWORD + "\",\"newPassword\":\"another-password\"}";

        // When
        HttpRequest change = HttpRequest.newBuilder(URI.create(serverUrl + "/api/v1/me/auth/password")).header("Authorization", "Bearer " + field(signedIn, "access_token"))
                .header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        int status = HttpClient.newHttpClient().send(change, HttpResponse.BodyHandlers.discarding()).statusCode();

        // Then
        assertThat(status).isEqualTo(204);
        assertThat(refresh(field(signedIn, "refresh_token")).getStatus().value()).isEqualTo(401);
    }

    @Test
    void refresh_whenTheAccountIsHeldForErasure_refuses() {
        // Given
        registered("USER");
        EntityExchangeResult<String> signedIn = login();
        assertThat(field(signedIn, "refresh_token")).isNotBlank();
        client.post().uri("/api/v1/me/privacy/erasure").header("Authorization", "Bearer " + field(signedIn, "access_token")).exchange()
                .expectStatus().isEqualTo(202);

        // When / Then
        assertThat(refresh(field(signedIn, "refresh_token")).getStatus().value()).isEqualTo(401);
    }

    @Test
    void erase_whenTheLoginIsErased_removesItsRefreshTokens() {
        // Given
        registered("USER");
        login();
        assertThat(storedRefreshTokens()).hasSize(1);

        // When
        loginErasure.erase(EMAIL);

        // Then
        assertThat(storedRefreshTokens()).isEmpty();
    }
}
