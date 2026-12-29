package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.planning.jobs.JobFailure;
import com.thiru.wealthlens.tax.planning.jobs.JobFailureRepository;
import com.thiru.wealthlens.tax.planning.jobs.JobLeaseRepository;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Running a tax job on request (W-336): {@code SUPER_USER} only, through the job's lease, and a name no job has refused naming
 * the ones there are. Called with the JDK's client, as {@code GazetteWatchEndpointIntegrationTest} explains.
 */
class TaxJobEndpointIntegrationTest extends AbstractIntegrationTest {

    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @Autowired
    private JobLeaseRepository leases;

    @Autowired
    private JobFailureRepository failures;

    @Test
    void run_whenTheOwnerAsksForAKnownJob_runsItAndReleasesTheLease() throws IOException, InterruptedException {
        // When
        HttpResponse<String> response = send(post("/api/v1/admin/tax/jobs/log-retention/run", "SUPER_USER"));

        // Then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"job\":\"log-retention\"").contains("\"ran\":true");
        assertThat(leases.count()).isZero();
    }

    /** The seven the application has; the Gazette watch ships off. */
    @Test
    void list_whenReadByTheOwner_namesEveryJobAndWhichCanRun() throws IOException, InterruptedException {
        // When
        HttpResponse<String> listed = send(get("/api/v1/admin/tax/jobs", "SUPER_USER"));

        // Then
        assertThat(listed.statusCode()).isEqualTo(200);
        assertThat(listed.body()).isEqualTo("[{\"name\":\"account-erasure\",\"canRun\":true},{\"name\":\"auto-archive\",\"canRun\":true},"
                + "{\"name\":\"gazette-watch\",\"canRun\":false},{\"name\":\"log-retention\",\"canRun\":true},"
                + "{\"name\":\"parse-documents\",\"canRun\":true},{\"name\":\"retention-purge\",\"canRun\":true},"
                + "{\"name\":\"staleness-sweep\",\"canRun\":true}]");
        assertThat(send(get("/api/v1/admin/tax/jobs", "USER")).statusCode()).isEqualTo(403);
    }

    @Test
    void run_whenAskedByAUser_isForbidden() throws IOException, InterruptedException {
        // When
        HttpResponse<String> response = send(post("/api/v1/admin/tax/jobs/log-retention/run", "USER"));

        // Then
        assertThat(response.statusCode()).isEqualTo(403);
    }

    @Test
    void run_whenNoJobHasTheName_isRefusedNamingTheJobs() throws IOException, InterruptedException {
        // When
        HttpResponse<String> response = send(post("/api/v1/admin/tax/jobs/nightly-cleanup/run", "SUPER_USER"));

        // Then
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("nightly-cleanup").contains("account-erasure").contains("staleness-sweep");
    }

    @Test
    void failures_whenReadByTheOwner_answersNewestFirstAndAllowsDismissing() throws IOException, InterruptedException {
        // Given
        JobFailure older = failure("gazette-watch", "tax_gazette_cursor", "no cursor", LocalDateTime.of(2026, 12, 1, 9, 0));
        JobFailure newer = failure("retention-purge", "tax year 2024-25", "no shipped pack", LocalDateTime.of(2026, 12, 6, 9, 0));

        // When
        HttpResponse<String> listed = send(get("/api/v1/admin/tax/jobs/failures", "SUPER_USER"));

        // Then
        assertThat(listed.statusCode()).isEqualTo(200);
        assertThat(listed.body().indexOf(newer.getId())).isLessThan(listed.body().indexOf(older.getId()));
        assertThat(listed.body()).contains("\"subject\":\"tax year 2024-25\"").contains("\"subject\":\"tax_gazette_cursor\"");

        // When — dismiss one, then ask again
        HttpResponse<String> dismissed = send(delete("/api/v1/admin/tax/jobs/failures/" + older.getId(), "SUPER_USER"));
        HttpResponse<String> missing = send(delete("/api/v1/admin/tax/jobs/failures/" + older.getId(), "SUPER_USER"));

        // Then
        assertThat(dismissed.statusCode()).isEqualTo(204);
        assertThat(missing.statusCode()).isEqualTo(404);
        assertThat(failures.findAll()).extracting(JobFailure::getId).containsExactly(newer.getId());
    }

    @Test
    void failures_whenAskedByAUser_areForbidden() throws IOException, InterruptedException {
        // Given
        JobFailure open = failure("gazette-watch", "tax_gazette_cursor", "no cursor", LocalDateTime.of(2026, 12, 6, 9, 0));

        // When / Then
        assertThat(send(get("/api/v1/admin/tax/jobs/failures", "USER")).statusCode()).isEqualTo(403);
        assertThat(send(delete("/api/v1/admin/tax/jobs/failures/" + open.getId(), "USER")).statusCode()).isEqualTo(403);
        assertThat(failures.findById(open.getId())).isPresent();
    }

    private JobFailure failure(String job, String subject, String reason, LocalDateTime failedAt) {
        JobFailure failure = new JobFailure();
        failure.setJob(job);
        failure.setSubject(subject);
        failure.setReason(reason);
        failure.setFailedAt(failedAt);
        return failures.save(failure);
    }

    private HttpRequest get(String path, String role) {
        return HttpRequest.newBuilder(URI.create(serverUrl + path))
                .header("Authorization", "Bearer " + generateToken("admin@example.com", role))
                .GET().build();
    }

    private HttpRequest delete(String path, String role) {
        return HttpRequest.newBuilder(URI.create(serverUrl + path))
                .header("Authorization", "Bearer " + generateToken("admin@example.com", role))
                .DELETE().build();
    }

    private HttpRequest post(String path, String role) {
        return HttpRequest.newBuilder(URI.create(serverUrl + path))
                .header("Authorization", "Bearer " + generateToken("admin@example.com", role))
                .POST(HttpRequest.BodyPublishers.noBody()).build();
    }

    private static HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
