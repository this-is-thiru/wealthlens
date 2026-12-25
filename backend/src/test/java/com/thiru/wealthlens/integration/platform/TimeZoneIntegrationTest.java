package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** A front end learns, before anyone signs in, the zone to show the app's UTC times in (D-958, W-403). */
class TimeZoneIntegrationTest extends AbstractIntegrationTest {

    @Test
    void timeZone_whenReadWithoutSigningIn_answersTheBusinessZone() throws IOException, InterruptedException {
        // When
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create(serverUrl + "/api/v1/public/settings/time-zone")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        // Then — application.yaml's app.time.zone
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonMapper.builder().build().readTree(response.body()).path("zone").asString()).isEqualTo("Asia/Kolkata");
    }
}
