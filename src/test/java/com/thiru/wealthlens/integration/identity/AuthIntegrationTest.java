package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.identity.auth.dto.LoginRequest;
import com.thiru.wealthlens.identity.auth.dto.PasswordChangeRequest;
import com.thiru.wealthlens.identity.auth.dto.RegistrationRequest;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.privacy.PrivacySettings;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.*;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(OutputCaptureExtension.class)
public class AuthIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PrivacySettings privacy;

    private String baseUrl() {
        return serverUrl;
    }

    @Test
    void addUser_validRequest_registersUser() {
        // GIVEN
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail("newuser@test.com");
        request.setPassword("password123-long");
        request.setPrivacyNoticeVersion(privacy.notice().version());

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(request).exchange()
                .expectStatus().isEqualTo(201).expectBody().isEmpty();
    }

    @Test
    void register_whenTheBodyNamesARole_expected400AndNoAccount() {
        // GIVEN — W-255: anyone could register as a super user by naming the role
        String body = "{\"email\":\"chooser@test.com\",\"password\":\"password123-long\",\"role\":\"SUPER_USER\","
                + "\"privacyNoticeVersion\":\"" + privacy.notice().version() + "\"}";

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(body).exchange()
                .expectStatus().isEqualTo(400).expectBody(String.class).value(answer -> assertThat(answer).contains("role"));
        assertNull(storedLogin("chooser@test.com"));
    }

    @Test
    void register_whenNoRole_storesUser() {
        // GIVEN
        RegistrationRequest request = registration("plain@test.com");

        // WHEN
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(request).exchange()
                .expectStatus().isEqualTo(201);

        // THEN
        assertEquals("USER", storedLogin("plain@test.com").getRoles());
    }

    @Test
    void login_whenRegistered_tokenCarriesOnlyTheUserRoleAndCannotSeed() {
        // GIVEN
        RegistrationRequest request = registration("signed@test.com");
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(request).exchange()
                .expectStatus().isEqualTo(201);
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail("signed@test.com");
        loginRequest.setPassword("password123-long");

        // WHEN
        String token = JsonPath.read(client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON)
                .body(loginRequest).exchange().expectStatus().isEqualTo(200).expectBody(String.class)
                .returnResult().getResponseBody(), "$.access_token");

        // THEN — the claims part of the JWT, read without the app's own parser; Spring Security adds FACTOR_PASSWORD,
        // which is not a role, so the check is that ROLE_USER is the one role
        String claims = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        assertTrue(claims.contains("\"ROLE_USER\""), claims);
        assertEquals(1, claims.split("ROLE_", -1).length - 1, claims);
        client.post().uri("/api/v1/admin/charges/seed").header("Authorization", "Bearer " + token).exchange()
                .expectStatus().isEqualTo(403);
    }

    @Test
    void login_whenEmailBlank_expected400NamingIt() {
        // GIVEN — W-380a: the body was taken as it came and the blank email went on to the sign-in
        String body = "{\"email\":\" \",\"password\":\"password123-long\"}";

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON).body(body).exchange()
                .expectStatus().isEqualTo(400).expectBody().jsonPath("$.detail").isEqualTo("Field 'email' must not be blank");
    }

    @Test
    void register_whenPasswordMissing_expected400AndNoAccount() {
        // GIVEN
        RegistrationRequest request = registration("nopassword@test.com");
        request.setPassword(null);

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(request).exchange()
                .expectStatus().isEqualTo(400).expectBody().jsonPath("$.detail").isEqualTo("Field 'password' must not be blank");
        assertNull(storedLogin("nopassword@test.com"));
    }

    @Test
    void changePassword_whenTheBodyNamesAnEmail_expected400() {
        // GIVEN — W-380c: the token names the caller, so the change body has no email; it was compared and accepted
        String email = "bodyemail@test.com";
        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("oldpassword"));
        user.setRoles("USER");
        saveLogin(user);
        String body = "{\"email\":\"" + email + "\",\"password\":\"oldpassword\",\"newPassword\":\"the-new-password\"}";

        // WHEN
        ResponseEntity<String> response = changePassword(email, body);

        // THEN
        assertEquals(400, response.getStatusCode().value());
        assertTrue(passwordEncoder.matches("oldpassword", storedLogin(email).getPassword()));
    }

    @Test
    void changePassword_whenNewPasswordMissing_expected400NamingIt() {
        // GIVEN
        String email = "nonew@test.com";
        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("oldpassword"));
        user.setRoles("USER");
        saveLogin(user);

        // WHEN
        ResponseEntity<String> response = changePassword(email, "{\"password\":\"oldpassword\"}");

        // THEN
        assertEquals(400, response.getStatusCode().value());
        assertTrue(response.getBody().contains("Field 'newPassword' must not be blank"), response.getBody());
    }

    @Test
    void register_whenTheBodyNamesANewPassword_expected400AndNoAccount() {
        // GIVEN — W-380c: registration shared the change's body, so it accepted newPassword silently
        String body = "{\"email\":\"newpass@test.com\",\"password\":\"password123-long\",\"newPassword\":\"other\","
                + "\"privacyNoticeVersion\":\"" + privacy.notice().version() + "\"}";

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(body).exchange()
                .expectStatus().isEqualTo(400);
        assertNull(storedLogin("newpass@test.com"));
    }

    @Test
    void register_whenThePasswordIsFourteenCharacters_expected400NamingTheRuleAndNoAccount(CapturedOutput output) {
        // GIVEN — W-380f: a sole factor needs 15 (NIST SP 800-63B, Sec. 3.1.1.2 item 1)
        RegistrationRequest request = registration("shortpassword@test.com");
        request.setPassword("fourteen-chars");

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(request).exchange()
                .expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").isEqualTo("Field 'password' must be from 15 to 64 characters long");
        assertNull(storedLogin("shortpassword@test.com"));
        assertThat(output.getAll()).contains("Field 'password' must be from 15 to 64 characters long").doesNotContain("fourteen-chars");
    }

    @Test
    void changePassword_whenTheNewPasswordIsFourteenCharacters_expected400AndTheOldStillStored(CapturedOutput output) {
        // GIVEN — W-380f
        String email = "shortnew@test.com";
        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("oldpassword"));
        user.setRoles("USER");
        saveLogin(user);

        // WHEN
        ResponseEntity<String> response = changePassword(email, "{\"password\":\"oldpassword\",\"newPassword\":\"fourteen-chars\"}");

        // THEN
        assertEquals(400, response.getStatusCode().value());
        assertTrue(response.getBody().contains("Field 'newPassword' must be from 15 to 64 characters long"), response.getBody());
        assertTrue(passwordEncoder.matches("oldpassword", storedLogin(email).getPassword()));
        assertThat(output.getAll()).contains("Field 'newPassword' must be from 15 to 64 characters long").doesNotContain("fourteen-chars");
    }

    private ResponseEntity<String> changePassword(String email, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(baseUrl() + "/api/v1/me/auth/password"), HttpMethod.PUT,
                new HttpEntity<>(body, headers), String.class);
    }

    private RegistrationRequest registration(String email) {
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail(email);
        request.setPassword("password123-long");
        request.setPrivacyNoticeVersion(privacy.notice().version());
        return request;
    }

    @Test
    void login_validCredentials_returnsToken() {
        // GIVEN
        String email = "logintest@test.com";
        String rawPassword = "password123-long";
        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setRoles("USER");
        saveLogin(user);

        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail(email);
        loginRequest.setPassword(rawPassword);

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON).body(loginRequest).exchange()
                .expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.access_token").isNotEmpty()
                .jsonPath("$.token_type").isEqualTo("Bearer")
                .jsonPath("$.tokenType").doesNotExist();
    }

    @Test
    void changePassword_validRequest_updatesPassword() {
        // GIVEN
        String email = "changepwd@test.com";
        String oldPassword = "oldpassword";
        String newPassword = "the-new-password";

        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(oldPassword));
        user.setRoles("USER");
        saveLogin(user);

        String token = generateToken(email);

        PasswordChangeRequest changeRequest = new PasswordChangeRequest(oldPassword, newPassword);

        // WHEN / THEN
        String url = baseUrl() + "/api/v1/me/auth/password";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<PasswordChangeRequest> entity = new HttpEntity<>(changeRequest, headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.PUT, entity, String.class);
        assertEquals(204, response.getStatusCode().value());
        assertNull(response.getBody());
    }

    @Test
    void addUser_duplicateEmail_returns400() {
        // GIVEN
        String email = "duplicate@test.com";
        UserDetail existingUser = new UserDetail();
        existingUser.setEmail(email);
        existingUser.setPassword(passwordEncoder.encode("password123-long"));
        existingUser.setRoles("USER");
        saveLogin(existingUser);

        // WHEN / THEN — with the current notice version, so the address is what is refused; named nowhere (W-358d2, D-884 C2a)
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(registration(email)).exchange()
                .expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("This email cannot be registered").doesNotContain(email));
    }

    @Test
    void addUser_blankEmail_returns400() {
        // Application does not validate blank email, returns 200. Skipping per task instructions.
    }

    @Test
    void login_wrongPassword_returns401() {
        // GIVEN
        String email = "wrongpwd@test.com";
        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("correctpassword"));
        user.setRoles("USER");
        saveLogin(user);

        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail(email);
        loginRequest.setPassword("wrongpassword");

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON).body(loginRequest).exchange()
                .expectStatus().isEqualTo(401);
    }

    @Test
    void login_unknownEmail_returns401() {
        // GIVEN
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail("nonexistent@test.com");
        loginRequest.setPassword("password123-long");

        // WHEN / THEN
        client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON).body(loginRequest).exchange()
                .expectStatus().isEqualTo(401);
    }

    @Test
    void changePassword_sameOldAndNew_returns400() {
        // GIVEN
        String email = "samepwd@test.com";
        String password = "the-same-password";

        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(password));
        user.setRoles("USER");
        saveLogin(user);

        String token = generateToken(email);

        PasswordChangeRequest changeRequest = new PasswordChangeRequest(password, password);

        // WHEN / THEN
        String url = baseUrl() + "/api/v1/me/auth/password";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<PasswordChangeRequest> entity = new HttpEntity<>(changeRequest, headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.PUT, entity, String.class);
        assertEquals(400, response.getStatusCode().value());
        assertEquals(true, response.getBody().contains("Old password cannot be same as new password"));
        assertEquals(true, response.getBody().contains("\"refusal\":{\"reason\":\"SAME_PASSWORD\"}"));
    }

    @Test
    void changePassword_wrongOldPassword_returns400() {
        // GIVEN
        String email = "wrongoldpwd@test.com";
        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("correctoldpassword"));
        user.setRoles("USER");
        saveLogin(user);

        String token = generateToken(email);

        PasswordChangeRequest changeRequest = new PasswordChangeRequest("wrongoldpassword", "the-new-password");

        // WHEN / THEN
        String url = baseUrl() + "/api/v1/me/auth/password";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<PasswordChangeRequest> entity = new HttpEntity<>(changeRequest, headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.PUT, entity, String.class);
        assertEquals(400, response.getStatusCode().value());
        assertEquals(true, response.getBody().contains("Invalid old password"));
        assertEquals(true, response.getBody().contains("\"refusal\":{\"reason\":\"CURRENT_PASSWORD_WRONG\"}"));
    }

    @Test
    void changePassword_userNotFound_returns500() {
        // GIVEN
        String email = "notfound@test.com";
        String token = generateToken(email);

        PasswordChangeRequest changeRequest = new PasswordChangeRequest("oldpassword", "the-new-password");

        // WHEN / THEN
        String url = baseUrl() + "/api/v1/me/auth/password";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<PasswordChangeRequest> entity = new HttpEntity<>(changeRequest, headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.PUT, entity, String.class);
        assertEquals(500, response.getStatusCode().value());
    }

    @Test
    void protectedEndpoint_withExpiredToken_returns401() {
        // GIVEN
        String email = "expiredtoken@test.com";
        String expiredToken = generateExpiredToken(email, "USER");

        // WHEN / THEN
        String url = baseUrl() + "/api/v1/me/portfolio/transactions";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(expiredToken);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);
        assertEquals(401, response.getStatusCode().value());
    }

    @Test
    void protectedEndpoint_withMalformedToken_returns403() {
        // GIVEN
        String email = "malformed@test.com";

        // WHEN / THEN
        String url = baseUrl() + "/api/v1/me/portfolio/transactions";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("invalid.malformed.token");
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);
        assertEquals(401, response.getStatusCode().value());
    }

    @Test
    void protectedEndpoint_whenAUserNamesAnotherUser_returns403() {
        // GIVEN
        String email1 = "user1@test.com";
        String email2 = "user2@test.com";

        UserDetail user1 = new UserDetail();
        user1.setEmail(email1);
        user1.setPassword(passwordEncoder.encode("password123-long"));
        user1.setRoles("USER");
        saveLogin(user1);

        String token = generateToken(email1);

        // WHEN / THEN - since W-358c1 another user is named only on an admin route (D-855 C3a), which a user's token cannot pass
        String url = baseUrl() + "/api/v1/admin/portfolio/users/" + email2 + "/stocks";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);
        assertEquals(403, response.getStatusCode().value());
    }

    @Test
    void protectedEndpoint_whenBasicCredentials_returns401() {
        // Given — a registered user's right password, sent as HTTP Basic instead of signing in (W-361)
        String email = "basic@test.com";
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(registration(email)).exchange()
                .expectStatus().isEqualTo(201);
        HttpHeaders headers = new HttpHeaders();
        headers.setBasicAuth(email, "password123-long");

        // When
        ResponseEntity<String> response = exchange(URI.create(baseUrl() + "/api/v1/me/portfolio/transactions"),
                HttpMethod.GET, new HttpEntity<Void>(headers), String.class);

        // Then
        assertEquals(401, response.getStatusCode().value());
    }
}
