package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * A request body carrying a property its DTO does not have is refused, not quietly trimmed (W-202, D-406).
 *
 * <p>W-201's probe sent an export's filter under {@code filters} where {@code EntityExportRequest} reads
 * {@code queryFilters}: the API answered 200 and exported every row, the filter simply gone. A misspelt or retired
 * field should cost the client a 400 that names it, not a plausible wrong answer.
 */
class RequestBodyStrictnessIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "strictness@test.com";
    private static final String EXPORT = "/api/v1/me/portfolio/stocks/download";

    @Test
    void post_whenTheBodyHasAPropertyTheRequestDoesNotHave_answers400NamingIt() {
        // Given
        String body = "{\"entityName\": \"assets\", \"emailAddresses\": [\"" + EMAIL + "\"], \"filters\": []}";

        // When / Then
        client.post().uri(EXPORT).header("Authorization", "Bearer " + generateToken(EMAIL)).contentType(MediaType.APPLICATION_JSON)
                .body(body).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("filters"));
    }

    @Test
    void post_whenTheSameBodyUsesTheRequestsOwnProperty_answers200() {
        // Given
        String body = "{\"entityName\": \"assets\", \"emailAddresses\": [\"" + EMAIL + "\"], \"queryFilters\": []}";

        // When / Then
        client.post().uri(EXPORT).header("Authorization", "Bearer " + generateToken(EMAIL)).contentType(MediaType.APPLICATION_JSON)
                .body(body).exchange().expectStatus().isEqualTo(200);
    }
}
