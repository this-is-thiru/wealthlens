package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.identity.auth.dto.LoginRequest;
import com.thiru.wealthlens.identity.auth.dto.RegistrationRequest;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.privacy.PersonalDataHolder;
import com.thiru.wealthlens.identity.privacy.PersonalDataItem;
import com.thiru.wealthlens.identity.privacy.PrivacyConsent;
import com.thiru.wealthlens.identity.privacy.PrivacyConsentRepository;
import com.thiru.wealthlens.identity.privacy.PrivacyNotice;
import com.thiru.wealthlens.identity.privacy.PrivacyRecordErasure;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;
import tools.jackson.databind.json.JsonMapper;

/**
 * The notice before consent (DPDP Act, 2023 s.5, s.6(10); Rules r.3; W-250): registration is refused unless it sends back the
 * version of the notice now published, and records the consent against it; an account registered before W-250 is given the
 * notice at its next sign-in, recorded once; and every store of personal data is described in the notice.
 */
class ConsentNoticeIntegrationTest extends AbstractIntegrationTest {

    private static final String ANU = "anu@example.com";

    private static final String PASSWORD = "secret-password-1";

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PrivacyConsentRepository privacyConsentRepository;

    @Autowired
    private List<PersonalDataHolder> holders;

    @Autowired
    private PrivacyRecordErasure privacyRecordErasure;

    @Test
    void register_whenThePublishedVersionIsSentBack_recordsTheConsentAgainstIt() {
        // Given
        String version = publishedVersion();

        // When
        register(version).expectStatus().isEqualTo(201);

        // Then — given at the registration, the moment the account's sign-in count also starts (W-249)
        PrivacyConsent consent = onlyConsentOf(ANU);
        assertThat(consent.getNoticeVersion()).isEqualTo(version);
        assertThat(consent.getGivenAt()).isEqualTo(storedLogin(ANU).getLastSignedInAt());
        assertThat(consent.getNoticedAt()).isNull();
    }

    @Test
    void register_whenNoVersionIsSent_isRefusedAndStoresNothing() {
        // When / Then
        register(null).expectStatus().isEqualTo(400);
        assertThat(storedLogin(ANU)).isNull();
        assertThat(privacyConsentRepository.findByEmail(ANU)).isEmpty();
    }

    @Test
    void register_whenAnotherVersionIsSent_isRefusedAndStoresNothing() {
        // When / Then — a notice the person was not shown
        register("0").expectStatus().isEqualTo(400);
        assertThat(storedLogin(ANU)).isNull();
        assertThat(privacyConsentRepository.findByEmail(ANU)).isEmpty();
    }

    @Test
    void login_whenTheAccountPredatesTheNotice_givesItAndRecordsItOnce() {
        // Given an account saved as registration did before W-250
        UserDetail user = new UserDetail();
        user.setEmail(ANU);
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setRoles("USER");
        user.setLastSignedInAt(LocalDateTime.of(2026, 1, 1, 0, 0));
        saveLogin(user);
        String version = publishedVersion();

        // When
        DocumentContext first = signIn();
        PrivacyConsent recorded = onlyConsentOf(ANU);
        signIn();

        // Then — s.5(2)(a): the link and version in the response; one record, its time unchanged by the second sign-in
        assertThat(first.read("$.privacy_notice", String.class)).isEqualTo("/privacy");
        assertThat(first.read("$.privacy_notice_version", String.class)).isEqualTo(version);
        assertThat(recorded.getNoticeVersion()).isEqualTo(version);
        assertThat(recorded.getNoticedAt()).isNotNull();
        assertThat(recorded.getGivenAt()).isNull();
        assertThat(onlyConsentOf(ANU).getNoticedAt()).isEqualTo(recorded.getNoticedAt());
    }

    @Test
    void login_whenTheAccountConsentedAtRegistration_addsNoNoticeRecord() {
        // Given
        register(publishedVersion()).expectStatus().isEqualTo(201);

        // When
        signIn();

        // Then
        PrivacyConsent consent = onlyConsentOf(ANU);
        assertThat(consent.getGivenAt()).isNotNull();
        assertThat(consent.getNoticedAt()).isNull();
    }

    @Test
    void erase_whenTheAccountIsErased_itsConsentGoesWithIt() {
        // Given
        register(publishedVersion()).expectStatus().isEqualTo(201);

        // When
        privacyRecordErasure.erase(ANU);

        // Then
        assertThat(privacyConsentRepository.findByEmail(ANU)).isEmpty();
    }

    @Test
    void notice_whenAStoreOfPersonalDataExists_describesItAndNothingElse() {
        // Given
        PrivacyNotice notice = publishedNotice();

        // When / Then — r.3(b)(i): a holder added without an entry, or an entry left after its holder, fails here
        assertThat(notice.consent().personalData()).extracting(PersonalDataItem::part)
                .containsExactlyInAnyOrderElementsOf(holders.stream().map(PersonalDataHolder::noticePart).toList());
    }

    @Test
    void notice_whenItDescribesTheSignIn_saysThePasswordIsKeptOnlyAsAOneWayHash() {
        // Given — W-388a (D-1092): it said "BCrypt", but passwords are written as Argon2id since W-358d3; it names no algorithm now
        PrivacyNotice notice = publishedNotice();

        // When
        String login = notice.consent().personalData().stream().filter(item -> item.part().equals("login")).findFirst()
                .orElseThrow().description();

        // Then
        assertThat(login).contains("your password (kept only as a one-way hash, never as itself)").doesNotContain("BCrypt");
    }

    @Test
    void notice_whenOpenedAsAPage_showsWhatTheNoticeBeforeConsentNeeds() {
        // Given
        PrivacyNotice notice = publishedNotice();

        // When
        String page = get("/privacy");

        // Then — r.3(b), (c); each value as application-integration-test.yaml states it
        assertThat(page).contains(notice.consent().personalData().stream().map(PersonalDataItem::description).toList());
        assertThat(page).contains(
                "plan your income tax, for you, while you keep your account",
                "Withdraw your consent at any time by asking for your whole account to be erased",
                "Data Protection Board of India, which works as a digital office (DPDP Rules r.20)",
                "(s.13(3))",
                notice.version());
    }

    private PrivacyNotice publishedNotice() {
        return JsonMapper.builder().build().readValue(get("/api/v1/public/privacy/rights"), PrivacyNotice.class);
    }

    private String publishedVersion() {
        return publishedNotice().version();
    }

    private static String get(String path) {
        try {
            HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                    URI.create(serverUrl + path)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("GET %s", path).isEqualTo(200);
            return response.body();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private ResponseSpec register(String version) {
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail(ANU);
        request.setPassword(PASSWORD);
        request.setPrivacyNoticeVersion(version);
        return client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(request).exchange();
    }

    private DocumentContext signIn() {
        LoginRequest request = new LoginRequest();
        request.setEmail(ANU);
        request.setPassword(PASSWORD);
        return JsonPath.parse(client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON).body(request)
                .exchange().expectStatus().isEqualTo(200).expectBody(String.class).returnResult().getResponseBody());
    }

    private PrivacyConsent onlyConsentOf(String email) {
        return privacyConsentRepository.findByEmail(email).orElseThrow();
    }
}
