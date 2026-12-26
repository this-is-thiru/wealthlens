package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocumentRepository;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/** W-131d1 (D-765 C2a): with the switch off, as every profile yaml ships it, each documents endpoint is a 503 and writes nothing. */
@TestPropertySource(properties = "app.tax.documents.enabled=false")
class DocumentSwitchOffIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "owner@example.com";

    @Autowired
    private StoredDocumentRepository documents;

    private HttpStatus status(HttpMethod method, String path, Object body, MediaType type) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(type);
        return HttpStatus.valueOf(exchange(URI.create(serverUrl + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class).getStatusCode().value());
    }

    @Test
    void everyDocumentsEndpoint_whenTheSwitchIsOff_isUnavailable() {
        // Given
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource("%PDF-1.4".getBytes(StandardCharsets.US_ASCII)) {
            @Override
            public String getFilename() {
                return "form-130.pdf";
            }
        });
        form.add("profileId", "p");
        form.add("taxYear", "2026");
        form.add("documentType", "FORM_130");

        // When / Then
        assertThat(status(HttpMethod.POST, "/documents", form, MediaType.MULTIPART_FORM_DATA)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(status(HttpMethod.GET, "/documents?profileId=p", null, MediaType.APPLICATION_JSON)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(status(HttpMethod.DELETE, "/documents/d", null, MediaType.APPLICATION_JSON)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(status(HttpMethod.GET, "/documents/d/parse", null, MediaType.APPLICATION_JSON)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(status(HttpMethod.POST, "/documents/d/confirm",
                "{\"attemptId\": \"a\", \"accepted\": [], \"corrected\": {}, \"rejected\": []}", MediaType.APPLICATION_JSON))
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(status(HttpMethod.GET, "/drafts/d/reconciliation", null, MediaType.APPLICATION_JSON)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(documents.findAll()).isEmpty();
    }
}
