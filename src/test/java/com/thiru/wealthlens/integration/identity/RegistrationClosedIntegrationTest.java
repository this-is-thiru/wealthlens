package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.identity.auth.dto.LoginRequest;
import com.thiru.wealthlens.identity.auth.dto.RegistrationRequest;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.privacy.PrivacyConsentRepository;
import com.thiru.wealthlens.identity.privacy.PrivacySettings;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

/** Closed registration must reveal nothing about an address and leave existing accounts usable (W-972). */
@TestPropertySource(properties = "app.auth.registration.open=false")
class RegistrationClosedIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "anu@example.com";
    private static final String PASSWORD = "secret-password-1";

    @Autowired
    private PrivacySettings privacy;

    @Autowired
    private PrivacyConsentRepository consents;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void register_whenTheAddressIsFree_refusesAndStoresNothing() {
        // Given
        String version = privacy.notice().version();

        // When / Then
        assertRegistrationClosed(version);
        assertThat(storedLogin(EMAIL)).isNull();
        assertThat(consents.findByEmail(EMAIL)).isEmpty();
    }

    @Test
    void register_whenTheAddressIsTaken_reportsOnlyThatRegistrationIsClosed() {
        // Given
        haveAccounts(EMAIL);

        // When / Then
        assertRegistrationClosed(privacy.notice().version());
    }

    @Test
    void register_whenTheNoticeVersionIsWrong_reportsOnlyThatRegistrationIsClosed() {
        // Given
        String wrongVersion = privacy.notice().version() + "-old";

        // When / Then
        assertRegistrationClosed(wrongVersion);
    }

    @Test
    void login_whenRegistrationIsClosed_signsInAnExistingUser() {
        // Given
        UserDetail user = new UserDetail();
        user.setEmail(EMAIL);
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setRoles("USER");
        saveLogin(user);
        LoginRequest request = new LoginRequest();
        request.setEmail(EMAIL);
        request.setPassword(PASSWORD);

        // When / Then
        client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON).body(request).exchange()
                .expectStatus().isEqualTo(200);
    }

    private void assertRegistrationClosed(String version) {
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail(EMAIL);
        request.setPassword(PASSWORD);
        request.setPrivacyNoticeVersion(version);

        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(request).exchange()
                .expectStatus().isEqualTo(400).expectBody()
                .jsonPath("$.detail").isEqualTo("Registration is closed")
                .jsonPath("$.refusal.reason").isEqualTo("REGISTRATION_CLOSED");
    }
}
