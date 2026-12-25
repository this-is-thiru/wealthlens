package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

/** The routes W-540m removed answer 404: the old temporary-transaction and held-trade views are gone. */
class RemovedRoutesIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "removed-routes@example.com";

    @Test
    void removedRoutes_whenCalled_answer404() {
        assertThat(status("/api/v1/me/portfolio/temporary-transactions")).isEqualTo(404);
        assertThat(status("/api/v1/me/portfolio/held-trades")).isEqualTo(404);
    }

    private int status(String path) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(EMAIL));
        ResponseEntity<String> answered = exchange(URI.create(serverUrl + path),
                HttpMethod.GET, new HttpEntity<>(headers), String.class);
        return answered.getStatusCode().value();
    }
}
