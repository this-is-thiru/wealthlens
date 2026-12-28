package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.privacy.AccountErasureRequest;
import com.thiru.wealthlens.identity.privacy.AccountErasureRequestRepository;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.tax.planning.jobs.AccountErasure;
import com.thiru.wealthlens.tax.planning.jobs.LogErasure;
import com.thiru.wealthlens.tax.planning.jobs.RetentionPurge;
import com.thiru.wealthlens.tax.planning.jobs.TaxJobRunner;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.testsupport.SettableClock;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

/**
 * A restore from a snapshot must not bring an erased person back (W-237f C2a′), on a clock the test sets. A restore is
 * simulated by putting back the rows a snapshot taken before the erasure would hold, while the erasure records, exported
 * before the restore and imported after, stay as they were.
 *
 * <p>Times by hand, with {@code erasure-hold} and {@code log-retention} both P1Y (application-integration-test.yaml): asked at
 * 2027-06-10T08:00Z → erased by the run at 2028-06-10T08:00Z; the snapshot is from 2028-06-01T00:00Z, between the two. An
 * erasure record done at 2028-06-10T08:00Z is kept by a run at 2029-06-10T07:59:59Z and erased at 2029-06-10T08:00:00Z.
 */
class ErasureReapplicationIntegrationTest extends AbstractIntegrationTest {

    private static final String ANU = "anu@example.com";
    private static final String BALA = "bala@example.com";
    private static final String OWNER = "owner@example.com";
    private static final String ASKED = "2027-06-10T08:00:00Z";
    private static final String ERASED = "2028-06-10T08:00:00Z";
    private static final String AFTER_THE_RESTORE = "2028-06-12T09:00:00Z";
    private static final String SNAPSHOT = "2028-06-01T00:00:00";
    private static final String PROFILE = "profile-anu-1";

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
    private TaxJobRunner runner;

    @Autowired
    private AccountErasure accountErasure;

    @Autowired
    private RetentionPurge retentionPurge;

    @Autowired
    private LogErasure logErasure;

    @Autowired
    private AccountErasureRequestRepository accountErasureRequestRepository;

    @Autowired
    private TaxpayerProfileRepository profiles;

    @BeforeEach
    void theDayAnuAsks() {
        clock.set(ASKED);
    }

    /** What a snapshot from before the erasure holds of a person: the login and a holding. */
    private void restoredAccountOf(String email) {
        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword("not-read-here");
        user.setRoles("USER");
        saveLogin(user);
        AssetEntity asset = new AssetEntity();
        asset.setEmail(email);
        asset.setAccountHolderId(ownHolderId(email));
        portfolioRepository.save(onFile(asset));
    }

    private long rowsOf(String email) {
        return portfolioRepository.findByEmail(email).size() + (storedLogin(email) != null ? 1 : 0);
    }

    private void accountErasedAt(String email, String asked, String erased) {
        restoredAccountOf(email);
        clock.set(asked);
        client.post().uri("/api/v1/me/privacy/erasure").header("Authorization", "Bearer " + generateToken(email)).exchange()
                .expectStatus().isEqualTo(202);
        clock.set(erased);
        runner.run(accountErasure);
    }

    /** The profile as a snapshot holds it; a restore replaces the stored row where there is one. */
    private void restoredProfile(String id) {
        TaxpayerProfile profile = new TaxpayerProfile();
        profile.setId(id);
        profile.setNewlyCreated(!profiles.existsById(id));
        profile.setEmail(ANU);
        profiles.save(profile);
    }

    private void profileErasureAskedByAnu() {
        client.post().uri("/api/v1/me/tax/profiles/" + PROFILE + "/erasure").header("Authorization", "Bearer " + generateToken(ANU))
                .exchange().expectStatus().isEqualTo(202);
    }

    private ResponseSpec reapply(String body, String role) {
        return client.post().uri("/api/v1/admin/privacy/erasure/reapply")
                .header("Authorization", "Bearer " + generateToken(OWNER, role)).contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange();
    }

    private ResponseSpec reapplySince(String snapshotTakenAt) {
        return reapply("{\"snapshotTakenAt\": \"" + snapshotTakenAt + "\"}", "SUPER_USER");
    }

    private AccountErasureRequest requestOf(String email) {
        return accountErasureRequestRepository.findFirstByEmailOrderByRequestedAtDesc(email).orElse(null);
    }

    /** {@code tax_profile_erasures} has no derived query by {@code profile_id} alone (only paired with erasedAt). */
    private long profileErasureCountFor(String profileId) {
        return new JdbcTemplate(postgresDataSource).queryForObject(
                "SELECT COUNT(*) FROM tax.tax_profile_erasures WHERE profile_id = ?", Long.class, profileId);
    }

    private LocalDateTime profileErasureErasedAtFor(String profileId) {
        return new JdbcTemplate(postgresDataSource).queryForObject(
                "SELECT erased_at FROM tax.tax_profile_erasures WHERE profile_id = ?", LocalDateTime.class, profileId);
    }

    @Test
    void reapply_whenAnAccountWasErasedAfterTheSnapshot_erasesTheRestoredRowsAndKeepsTheFirstErasedAt() {
        // Given
        accountErasedAt(ANU, ASKED, ERASED);
        assertThat(rowsOf(ANU)).isZero();
        restoredAccountOf(ANU);
        clock.set(AFTER_THE_RESTORE);

        // When
        reapplySince(SNAPSHOT).expectStatus().isEqualTo(200).expectBody().jsonPath("$.accountsErased").isEqualTo(List.of(ANU))
                .jsonPath("$.accountsHeld").isEmpty();

        // Then
        assertThat(rowsOf(ANU)).isZero();
        assertThat(requestOf(ANU).getErasedAt()).isEqualTo(LocalDateTime.parse("2028-06-10T08:00:00"));
    }

    @Test
    void reapply_whenCalledAgain_changesNothing() {
        // Given
        accountErasedAt(ANU, ASKED, ERASED);
        restoredAccountOf(ANU);
        clock.set(AFTER_THE_RESTORE);
        reapplySince(SNAPSHOT).expectStatus().isEqualTo(200);

        // When
        reapplySince(SNAPSHOT).expectStatus().isEqualTo(200).expectBody().jsonPath("$.accountsErased").isEqualTo(List.of(ANU));

        // Then
        assertThat(rowsOf(ANU)).isZero();
        assertThat(requestOf(ANU).getErasedAt()).isEqualTo(LocalDateTime.parse("2028-06-10T08:00:00"));
    }

    @Test
    void reapply_whenAnAccountWasErasedBeforeTheSnapshotAndRegisteredAgain_leavesTheNewAccountWhole() {
        // Given — Bala asked 2027-05-01, erased by the run of 2028-05-01, registered again on 2028-05-15
        accountErasedAt(BALA, "2027-05-01T08:00:00Z", "2028-05-01T08:00:00Z");
        clock.set("2028-05-15T08:00:00Z");
        restoredAccountOf(BALA);
        clock.set(AFTER_THE_RESTORE);

        // When
        reapplySince(SNAPSHOT).expectStatus().isEqualTo(200).expectBody().jsonPath("$.accountsErased").isEmpty();

        // Then
        assertThat(rowsOf(BALA)).isEqualTo(2);
    }

    @Test
    void reapply_whenAnAccountWasAskedForAfterTheSnapshot_holdsItsRestoredProfileFromTheFirstRequest() {
        // Given — the snapshot predates the request, so the restored profile is not held
        restoredAccountOf(ANU);
        client.post().uri("/api/v1/me/privacy/erasure").header("Authorization", "Bearer " + generateToken(ANU)).exchange()
                .expectStatus().isEqualTo(202);
        restoredProfile(PROFILE);
        clock.set("2027-06-12T09:00:00Z");

        // When
        reapplySince("2027-06-01T00:00:00").expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.accountsHeld").isEqualTo(List.of(ANU));

        // Then
        assertThat(profiles.findById(PROFILE).orElseThrow().getErasureRequestedAt())
                .isEqualTo(LocalDateTime.parse("2027-06-10T08:00:00"));
    }

    @Test
    void reapply_whenAProfileWasErasedAfterTheSnapshot_erasesTheRestoredProfile() {
        // Given
        restoredProfile(PROFILE);
        profileErasureAskedByAnu();
        clock.set(ERASED);
        runner.run(retentionPurge);
        assertThat(profiles.findById(PROFILE)).isEmpty();
        restoredProfile(PROFILE);
        clock.set(AFTER_THE_RESTORE);

        // When
        reapplySince(SNAPSHOT).expectStatus().isEqualTo(200).expectBody().jsonPath("$.profiles").isEqualTo(List.of(PROFILE))
                .jsonPath("$.accountsErased").isEmpty();

        // Then
        assertThat(profiles.findById(PROFILE)).isEmpty();
        assertThat(profileErasureErasedAtFor(PROFILE)).isEqualTo(LocalDateTime.parse("2028-06-10T08:00:00"));
    }

    @Test
    void reapply_whenAProfileWasAskedForAfterTheSnapshot_holdsTheRestoredProfileFromTheRequest() {
        // Given
        restoredProfile(PROFILE);
        profileErasureAskedByAnu();
        restoredProfile(PROFILE);
        clock.set("2027-06-12T09:00:00Z");

        // When
        reapplySince("2027-06-01T00:00:00").expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.profiles").isEqualTo(List.of(PROFILE));

        // Then
        assertThat(profiles.findById(PROFILE).orElseThrow().getErasureRequestedAt())
                .isEqualTo(LocalDateTime.parse("2027-06-10T08:00:00"));
    }

    @Test
    void logRetention_whenAProfileErasureRecordReachesItsYear_erasesItAndNotBefore() {
        // Given
        restoredProfile(PROFILE);
        profileErasureAskedByAnu();
        clock.set(ERASED);
        runner.run(retentionPurge);

        // When — a second before the year
        clock.set("2029-06-10T07:59:59Z");
        runner.run(logErasure);

        // Then
        assertThat(profileErasureCountFor(PROFILE)).isEqualTo(1);

        // When — at the year
        clock.set("2029-06-10T08:00:00Z");
        runner.run(logErasure);

        // Then
        assertThat(profileErasureCountFor(PROFILE)).isZero();
    }

    @Test
    void reapply_whenTheTimeIsMissingOrInTheFuture_isRefused() {
        // Given
        clock.set(AFTER_THE_RESTORE);

        // When / Then
        reapply("{}", "SUPER_USER").expectStatus().isEqualTo(400);
        reapplySince("2028-06-12T09:00:01").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("SNAPSHOT_TIME_IN_FUTURE");
    }

    @Test
    void reapply_whenNotTheOwner_isForbidden() {
        // When / Then
        reapply("{\"snapshotTakenAt\": \"" + SNAPSHOT + "\"}", "USER").expectStatus().isEqualTo(403);
    }
}
