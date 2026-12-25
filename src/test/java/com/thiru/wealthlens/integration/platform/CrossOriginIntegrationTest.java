package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A browser front end on another origin asks before each call that carries a token (a CORS preflight); a method the answer
 * leaves out is never sent. PUT, PATCH and DELETE were left out, so the front end could not set a broker's import start. It hides
 * from the front end every header the answer does not name, so the count of held trades read as none (W-703).
 */
class CrossOriginIntegrationTest extends AbstractIntegrationTest {

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PUT", "PATCH", "DELETE"})
    void preflight_whenAFrontEndOnAnotherOriginAsksForAMethod_allowsIt(String method) throws IOException, InterruptedException {
        // Given -- the preflight Edge sent before PUT /api/v1/me/portfolio/broker-import-starts from an Angular dev server
        HttpRequest preflight = HttpRequest.newBuilder(
                        URI.create(serverUrl + "/api/v1/me/portfolio/broker-import-starts"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "http://localhost:4200")
                .header("Access-Control-Request-Method", method)
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .build();

        // When
        HttpResponse<String> response = HttpClient.newHttpClient().send(preflight, HttpResponse.BodyHandlers.ofString());

        // Then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Methods")).hasValueSatisfying(allowed -> assertThat(allowed).contains(method));
    }

    @ParameterizedTest
    @ValueSource(strings = {"X-Held-Trades", "ETag", "Retry-After", "X-Request-Id"})
    void answer_whenAFrontEndOnAnotherOriginAsks_letsItReadTheHeader(String header) throws IOException, InterruptedException {
        // Given
        HttpRequest holdings = HttpRequest.newBuilder(URI.create(serverUrl + "/api/v1/me/portfolio/stocks"))
                .header("Origin", "http://localhost:4200")
                .header("Authorization", "Bearer " + generateToken("cross-origin@example.com"))
                .build();

        // When
        HttpResponse<String> response = HttpClient.newHttpClient().send(holdings, HttpResponse.BodyHandlers.ofString());

        // Then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("X-Held-Trades")).hasValue("0");
        assertThat(response.headers().allValues("Access-Control-Expose-Headers"))
                .flatExtracting(names -> List.of(names.split(",\\s*"))).contains(header);
    }
}
