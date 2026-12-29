package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.calculator.dto.FinanceRequest;
import com.thiru.wealthlens.portfolio.calculator.dto.FinanceResponse;
import com.thiru.wealthlens.portfolio.calculator.dto.enums.CalculationType;
import com.thiru.wealthlens.portfolio.calculator.service.FinancesService;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

public class FinancesIntegrationTest extends AbstractIntegrationTest {

    private static final String TEST_EMAIL = "finance@test.com";

    @Autowired
    private FinancesService financesService;

    private String baseUrl() {
        return serverUrl;
    }

    @Test
    void calculate_whenEmi_shouldReturnEmi() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        FinanceRequest request = new FinanceRequest();
        request.setCalculationType(CalculationType.EMI);
        request.setPrincipalAmount(100000.0);
        request.setRateOfInterest(12.0);
        request.setTimePeriod(12);

        // WHEN
        String url = baseUrl() + "/api/v1/public/finances/calculate";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<FinanceRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<FinanceResponse> response = exchange(URI.create(url), HttpMethod.POST, entity, FinanceResponse.class);

        // THEN
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().getEmiAmount() > 0);
    }

    @Test
    void calculate_whenTotalAmount_shouldReturnTotal() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        FinanceRequest request = new FinanceRequest();
        request.setCalculationType(CalculationType.TOTAL_AMOUNT);
        request.setPrincipalAmount(50000.0);
        request.setRateOfInterest(10.0);
        request.setTimePeriod(6);

        // WHEN
        String url = baseUrl() + "/api/v1/public/finances/calculate";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<FinanceRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<FinanceResponse> response = exchange(URI.create(url), HttpMethod.POST, entity, FinanceResponse.class);

        // THEN
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        // Final amount should be > 0 for valid inputs
        assertTrue(response.getBody().getFinalAmount() > 0.0);
    }

    @Test
    void calculate_whenRateOfInterest_solvesFromPayments() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        FinanceRequest request = new FinanceRequest();
        request.setCalculationType(CalculationType.RATE_OF_INTEREST);
        request.setRateOfInterest(8.5);
        request.setPrincipalAmount(100000);
        request.setEmiAmount(8885);
        request.setTimePeriod(12);

        // WHEN
        String url = baseUrl() + "/api/v1/public/finances/calculate";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<FinanceRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<FinanceResponse> response = exchange(URI.create(url), HttpMethod.POST, entity, FinanceResponse.class);

        // THEN
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertThat(response.getBody().getRateOfInterest()).isEqualTo(12.0026);
    }

    @Test
    void calculate_whenNone_shouldThrow400() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        FinanceRequest request = new FinanceRequest();
        request.setCalculationType(CalculationType.NONE);

        // WHEN
        String url = baseUrl() + "/api/v1/public/finances/calculate";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<FinanceRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.POST, entity, String.class);

        // THEN
        assertEquals(400, response.getStatusCode().value());
    }

    @Test
    void calculate_whenZeroPrincipal_shouldReturnZero() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        FinanceRequest request = new FinanceRequest();
        request.setCalculationType(CalculationType.EMI);
        request.setPrincipalAmount(0.0);
        request.setRateOfInterest(12.0);
        request.setTimePeriod(12);

        // WHEN
        String url = baseUrl() + "/api/v1/public/finances/calculate";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<FinanceRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<FinanceResponse> response = exchange(URI.create(url), HttpMethod.POST, entity, FinanceResponse.class);

        // THEN - EMI with 0 principal should be 0
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertEquals(0, response.getBody().getEmiAmount());
    }

    @Test
    void interestRate_whenMonthsZero_expected400NamingIt() {
        // GIVEN — W-371a: months 0 failed inside the solve and answered a 400 naming nothing
        String body = "{\"initialAmount\":5000,\"stepUpRate\":0.01,\"stepUpFrequency\":\"MONTHLY\",\"months\":0,\"targetAmount\":100}";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        // WHEN
        ResponseEntity<String> response = exchange(URI.create(baseUrl() + "/api/v1/public/finances/interest-rate"),
                HttpMethod.POST, new HttpEntity<>(body, headers), String.class);

        // THEN
        assertEquals(400, response.getStatusCode().value());
        assertTrue(response.getBody().contains("Field 'months' must be greater than 0"), response.getBody());
    }

    @Test
    void calculateLoan_whenAnonymous_returnsScheduleAndIndependentChanges() {
        // Given
        String body = """
                {"calculationType":"EMI","principalAmount":1000000,"rateOfInterest":9,"months":120,
                 "changes":{"extra":{"frequency":"MONTHLY","amount":1000},"otherMonths":[96],"otherRates":[8.5]}}
                """;
        // When
        ResponseSpec response = client.post().uri("/api/v1/public/finances/loans")
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
        // Then
        response.expectStatus().isEqualTo(200).expectBody().jsonPath("$.loan.totalRepaid").isEqualTo(1520078.22)
                .jsonPath("$.schedule.length()").isEqualTo(120).jsonPath("$.schedule[119].balance").isEqualTo(0.0)
                .jsonPath("$.extra.interestSaved").isEqualTo(64582.39).jsonPath("$.extra.monthsSaved").isEqualTo(13)
                .jsonPath("$.otherMonths[0].loan.totalInterest").isEqualTo(406384.57)
                .jsonPath("$.otherRates[0].loan.totalInterest").isEqualTo(487798.89);
    }

    @Test
    void calculateSIP_whenAnonymous_returnsRaisedProjection() {
        // Given
        String body = """
                {"calculationType":"FUTURE_VALUE","initialAmount":5000,"annualReturnPercent":12,"months":120,
                 "stepUpPercent":10,"stepUpFrequency":"YEARLY"}
                """;
        // When
        ResponseSpec response = client.post().uri("/api/v1/public/finances/sips")
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
        // Then
        response.expectStatus().isEqualTo(200).expectBody().jsonPath("$.invested").isEqualTo(956245.48)
                .jsonPath("$.futureValue").isEqualTo(1634449.24).jsonPath("$.years.length()").isEqualTo(10);
    }

    @Test
    void calculateSip_whenAnonymousAndReturnAsked_answersTheReturn() {
        // Given
        String body = """
                {"calculationType":"ANNUAL_RETURN","initialAmount":5000,"targetAmount":1120179.45,"months":120}
                """;
        // When
        ResponseSpec response = client.post().uri("/api/v1/public/finances/sips")
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
        // Then
        response.expectStatus().isEqualTo(200).expectBody().jsonPath("$.annualReturnPercent").isEqualTo(12.0)
                .jsonPath("$.futureValue").isEqualTo(1120179.45);
    }

    @Test
    void calculateLoan_whenAnonymousAndRateMissing_returnsProblemNamingRate() {
        // Given
        String body = """
                {"calculationType":"EMI","principalAmount":100000,"months":12}
                """;
        // When
        ResponseSpec response = client.post().uri("/api/v1/public/finances/loans")
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
        // Then
        response.expectStatus().isEqualTo(400).expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.status").isEqualTo(400)
                .jsonPath("$.detail").isEqualTo("Field 'rateOfInterest' is required")
                .jsonPath("$.refusal.reason").isEqualTo("FIELD_MISSING").jsonPath("$.refusal.field").isEqualTo("rateOfInterest");
    }

    @Test
    void calculateLoan_whenThePaymentNeverEndsIt_givesTheAmountItMustExceed() {
        // Given — 10,00,000 × 12 / 1,200 = 10,000 of interest in the first month
        String body = """
                {"calculationType":"TIME_PERIOD","principalAmount":1000000,"rateOfInterest":12,"monthlyPayment":9000}
                """;
        // When
        ResponseSpec response = client.post().uri("/api/v1/public/finances/loans")
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
        // Then
        response.expectStatus().isEqualTo(400).expectBody().jsonPath("$.refusal.reason").isEqualTo("PAYMENT_WITHIN_INTEREST")
                .jsonPath("$.refusal.mustExceed").isEqualTo(10000.0);
    }
}
