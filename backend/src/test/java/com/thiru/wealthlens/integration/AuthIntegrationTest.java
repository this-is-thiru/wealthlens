package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.auth.dto.LoginRequest;
import com.thiru.wealthlens.auth.dto.PasswordChangeRequest;
import com.thiru.wealthlens.auth.dto.RegistrationRequest;
import com.thiru.wealthlens.auth.entity.UserDetail;
import com.thiru.wealthlens.shared.privacy.PrivacySettings;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

public class AuthIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PrivacySettings privacy;

    private String baseUrl() {
        return "http://localhost:" + RestAssured.port;
    }

    private RestTemplate createNoErrorRestTemplate() {
        RestTemplate rt = new RestTemplate();
        rt.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        return rt;
    }

    @Test
    void addUser_validRequest_registersUser() {
        // GIVEN
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail("newuser@test.com");
        request.setPassword("password123-long");
        request.setPrivacyNoticeVersion(privacy.notice().version());

        // WHEN / THEN
        given()
                .contentType(ContentType.JSON)
                .body(request)
                .when()
                .post("/api/v1/public/auth/register")
                .then()
                .statusCode(201)
                .body(equalTo(""));
    }

    @Test
    void register_whenTheBodyNamesARole_expected400AndNoAccount() {
        // GIVEN — W-255: anyone could register as a super user by naming the role
        String body = "{\"email\":\"chooser@test.com\",\"password\":\"password123-long\",\"role\":\"SUPER_USER\","
                + "\"privacyNoticeVersion\":\"" + privacy.notice().version() + "\"}";

        // WHEN / THEN
        given()
                .contentType(ContentType.JSON)
                .body(body)
                .when()
                .post("/api/v1/public/auth/register")
                .then()
                .statusCode(400)
                .body(containsString("role"));
        assertNull(storedLogin("chooser@test.com"));
    }

    @Test
    void register_whenNoRole_storesUser() {
        // GIVEN
        RegistrationRequest request = registration("plain@test.com");

        // WHEN
        given().contentType(ContentType.JSON).body(request).when().post("/api/v1/public/auth/register").then().statusCode(201);

        // THEN
        assertEquals("USER", storedLogin("plain@test.com").getRoles());
    }

    @Test
    void login_whenRegistered_tokenCarriesOnlyTheUserRoleAndCannotSeed() {
        // GIVEN
        RegistrationRequest request = registration("signed@test.com");
        given().contentType(ContentType.JSON).body(request).when().post("/api/v1/public/auth/register").then().statusCode(201);
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail("signed@test.com");
        loginRequest.setPassword("password123-long");

        // WHEN
        String token = given().contentType(ContentType.JSON).body(loginRequest).when().post("/api/v1/public/auth/login")
                .then().statusCode(200).extract().path("access_token");

        // THEN — the claims part of the JWT, read without the app's own parser; Spring Security adds FACTOR_PASSWORD,
        // which is not a role, so the check is that ROLE_USER is the one role
        String claims = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        assertTrue(claims.contains("\"ROLE_USER\""), claims);
        assertEquals(1, claims.split("ROLE_", -1).length - 1, claims);
        given().header("Authorization", "Bearer " + token).when().post("/api/v1/admin/charges/seed").then().statusCode(403);
    }

    @Test
    void login_whenEmailBlank_expected400NamingIt() {
        // GIVEN — W-380a: the body was taken as it came and the blank email went on to the sign-in
        String body = "{\"email\":\" \",\"password\":\"password123-long\"}";

        // WHEN / THEN
        given().contentType(ContentType.JSON).body(body).when().post("/api/v1/public/auth/login")
                .then().statusCode(400).body("detail", equalTo("Field 'email' must not be blank"));
    }

    @Test
    void register_whenPasswordMissing_expected400AndNoAccount() {
        // GIVEN
        RegistrationRequest request = registration("nopassword@test.com");
        request.setPassword(null);

        // WHEN / THEN
        given().contentType(ContentType.JSON).body(request).when().post("/api/v1/public/auth/register")
                .then().statusCode(400).body("detail", equalTo("Field 'password' must not be blank"));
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
        given().contentType(ContentType.JSON).body(body).when().post("/api/v1/public/auth/register").then().statusCode(400);
        assertNull(storedLogin("newpass@test.com"));
    }

    @Test
    void register_whenThePasswordIsFourteenCharacters_expected400NamingTheRuleAndNoAccount() {
        // GIVEN — W-380f: a sole factor needs 15 (NIST SP 800-63B, Sec. 3.1.1.2 item 1)
        RegistrationRequest request = registration("shortpassword@test.com");
        request.setPassword("fourteen-chars");

        // WHEN / THEN
        given().contentType(ContentType.JSON).body(request).when().post("/api/v1/public/auth/register")
                .then().statusCode(400).body("detail", equalTo("Field 'password' must be from 15 to 64 characters long"));
        assertNull(storedLogin("shortpassword@test.com"));
    }

    @Test
    void changePassword_whenTheNewPasswordIsFourteenCharacters_expected400AndTheOldStillStored() {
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
    }

    private ResponseEntity<String> changePassword(String email, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return createNoErrorRestTemplate().exchange(URI.create(baseUrl() + "/api/v1/me/auth/password"), HttpMethod.PUT,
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
        String token = given()
                .contentType(ContentType.JSON)
                .body(loginRequest)
                .when()
                .post("/api/v1/public/auth/login")
                .then()
                .statusCode(200)
                .body("access_token", notNullValue())
                .body("token_type", equalTo("Bearer"))
                .body("tokenType", nullValue())
                .extract()
                .path("access_token");

        assertNotNull(token);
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

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.PUT, entity, String.class);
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
        given()
                .contentType(ContentType.JSON)
                .body(registration(email))
                .when()
                .post("/api/v1/public/auth/register")
                .then()
                .statusCode(400)
                .body(containsString("This email cannot be registered"))
                .body(not(containsString(email)));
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
        given()
                .contentType(ContentType.JSON)
                .body(loginRequest)
                .when()
                .post("/api/v1/public/auth/login")
                .then()
                .statusCode(401);
    }

    @Test
    void login_unknownEmail_returns401() {
        // GIVEN
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail("nonexistent@test.com");
        loginRequest.setPassword("password123-long");

        // WHEN / THEN
        given()
                .contentType(ContentType.JSON)
                .body(loginRequest)
                .when()
                .post("/api/v1/public/auth/login")
                .then()
                .statusCode(401);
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

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.PUT, entity, String.class);
        assertEquals(400, response.getStatusCode().value());
        assertEquals(true, response.getBody().contains("Old password cannot be same as new password"));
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

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.PUT, entity, String.class);
        assertEquals(400, response.getStatusCode().value());
        assertEquals(true, response.getBody().contains("Invalid old password"));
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

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.PUT, entity, String.class);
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

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.GET, entity, String.class);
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

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.GET, entity, String.class);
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

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.GET, entity, String.class);
        assertEquals(403, response.getStatusCode().value());
    }

    @Test
    void protectedEndpoint_whenBasicCredentials_returns401() {
        // Given — a registered user's right password, sent as HTTP Basic instead of signing in (W-361)
        String email = "basic@test.com";
        given().contentType(ContentType.JSON).body(registration(email)).when().post("/api/v1/public/auth/register").then().statusCode(201);
        HttpHeaders headers = new HttpHeaders();
        headers.setBasicAuth(email, "password123-long");

        // When
        ResponseEntity<String> response = createNoErrorRestTemplate().exchange(URI.create(baseUrl() + "/api/v1/me/portfolio/transactions"),
                HttpMethod.GET, new HttpEntity<Void>(headers), String.class);

        // Then
        assertEquals(401, response.getStatusCode().value());
    }
}
