package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A draft holding a sovereign gold bond's RBI redemption and another bond's exchange sale is computed over the real routes,
 * database and rule packs, the redemption left out of the head and the sale charged (W-437b, D-1086); and refused, naming the
 * fact, where the redemption's row predates V19 and carries no maturity.
 *
 * <p>By hand, TY 2026-27, an individual, the default regime, computed on 6-11-2026. Salary 1,75,000 − 75,000 standard deduction
 * = 1,00,000. The redemption: subscribed off-exchange on 1-6-2018 for 3,00,000, redeemed off-exchange on its maturity date,
 * 1-6-2026, for 7,00,000 — held from original issue till maturity, so no transfer (2025 s.70(1)(x) as substituted by FA 2026
 * s.43): nothing. The sale: bought on NSE on 1-6-2024 for 5,00,000, sold on NSE on 1-7-2026 for 15,00,000 — more than twelve
 * months (s.2(101)(b)(i)), so the long-term gain of 10,00,000 is the s.197 part. The 4,00,000 nil slab takes the 1,00,000 salary
 * and 3,00,000 of the gain (the shortfall); 7,00,000 × 12.5% (s.197(1)(b)) = 87,500; no slab-rate tax, so no rebate (s.156(3));
 * cess 4% = 3,500; bill 91,000. Had the redemption been charged, its 4,00,000 would have raised the bill.
 */
class GoldBondDraftIntegrationTest extends AbstractIntegrationTest {

    /** The day every computation here is made on. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-11-06T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "gold-bond-holder@example.com";
    private static final String OFF_EXCHANGE = "OFF_EXCHANGE";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ENTRIES = """
            [{"op": "add", "path": "/entered/employments/-", "value": {
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 175000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
             {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"},
             {"op": "replace", "path": "/filing/taxAtSource", "value": {"amountInRupees": 0}}]""";

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    private ResponseEntity<String> call(HttpMethod method, String token, String path, String body) {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (method == HttpMethod.PATCH) {
            headers.set(HttpHeaders.IF_MATCH, "\"rev-0\"");
        }
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    /** One disposal of a gold bond lot, at no charge. */
    private void disposal(String id, String[] exchanges, LocalDate[] dates, double[] prices, LocalDate maturesOn) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(id);
        row.setEmail(OWNER);
        row.setAccountHolderId(ownHolderId(OWNER));
        row.setStockCode("SGB-" + id);
        row.setAssetType(AssetType.GOLD_BOND);
        row.setBuyExchangeName(exchanges[0]);
        row.setSellExchangeName(exchanges[1]);
        row.setBuyDate(dates[0]);
        row.setSellDate(dates[1]);
        row.setMaturityDate(maturesOn);
        row.setBuyQuantity(1.0);
        row.setSellQuantity(1.0);
        row.setCorporateActionAdjustedBuyPrice(prices[0]);
        row.setSellPrice(prices[1]);
        row.setBuyChargeBreakup(Map.of());
        row.setSellChargeBreakup(Map.of());
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        saveTradeOutcome(row);
    }

    private void redemption(LocalDate maturesOn) {
        disposal("redeemed", new String[] {OFF_EXCHANGE, OFF_EXCHANGE},
                new LocalDate[] {LocalDate.of(2018, 6, 1), LocalDate.of(2026, 6, 1)}, new double[] {300000, 700000}, maturesOn);
    }

    private void exchangeSale() {
        disposal("sold", new String[] {"NSE", "NSE"}, new LocalDate[] {LocalDate.of(2024, 6, 1), LocalDate.of(2026, 7, 1)},
                new double[] {500000, 1500000}, LocalDate.of(2032, 6, 1));
    }

    /** A profile holding the portfolio and its TY 2026-27 draft with the salary; the draft's id. */
    private String draft() {
        String owner = generateToken(OWNER);
        call(HttpMethod.POST, owner, "/api/v1/me/tax/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": "%s"}""".formatted(ownHolderId(OWNER)));
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, owner, "/api/v1/me/tax/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}");
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = call(HttpMethod.PATCH, owner, "/api/v1/me/tax/drafts/" + draftId, ENTRIES);
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }

    private ResponseEntity<String> compute(String draftId) {
        return call(HttpMethod.POST, generateToken(OWNER), "/api/v1/me/tax/drafts/" + draftId + "/compute",
                "{\"regime\": \"NEW_TAX_REGIME\"}");
    }

    private static JsonNode bucketWith(JsonNode buckets, String field, String value) {
        return StreamSupport.stream(buckets.spliterator(), false)
                .filter(bucket -> bucket.hasNonNull(field) && bucket.get(field).asString().equals(value))
                .findFirst().orElseThrow(() -> new AssertionError("No bucket has " + field + " " + value + ": " + buckets));
    }

    @Test
    void compute_whenABondIsRedeemedAtMaturityBesideAnExchangeSale_chargesOnlyTheSale() {
        // Given
        redemption(LocalDate.of(2026, 6, 1));
        exchangeSale();
        String draftId = draft();

        // When
        ResponseEntity<String> computed = compute(draftId);

        // Then
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode view = JSON.readTree(computed.getBody());
        assertThat(view.at("/tax/bill/amountInRupees").decimalValue()).isEqualByComparingTo(new BigDecimal("91000"));
        JsonNode buckets = JSON.readTree(call(HttpMethod.GET, generateToken(OWNER), "/api/v1/me/tax/computations/"
                + view.at("/tax/receipt").asString(), null).getBody()).at("/tax/capitalGainsBuckets");
        assertThat(buckets).hasSize(2);
        assertThat(bucketWith(buckets, "leftOutBy", "CG-GOLD-BOND-REDEMPTION").get("termRow").isNull()).isTrue();
        JsonNode sale = bucketWith(buckets, "termRow", "CG-TERM-GOLD-BOND-LISTED");
        assertThat(sale.get("term").asString()).isEqualTo("LONG_TERM");
        assertThat(sale.get("monthsRead").asInt()).isEqualTo(12);
    }

    /** Posts to a route and answers its body, refusing any but a success. */
    private String post(String token, String path, String body) {
        ResponseEntity<String> answer = call(HttpMethod.POST, token, path, body);
        assertThat(answer.getStatusCode().is2xxSuccessful()).as(answer.getBody()).isTrue();
        return answer.getBody();
    }

    @Test
    void compute_whenAnAllottedBondIsRedeemedAtItsRegisteredMaturity_chargesOnlyTheSale() {
        // Given -- W-540q12: allotted by the issue, so no lot names a venue or a maturity; the registry holds the day, and the
        // redemption is entered without it. The same figures as the subscribed bond's, so the same bill by hand
        registerIsins("SGB-ALLOTTED");
        String owner = generateToken(OWNER);
        post(generateToken("gold-bond-admin@example.com", "SUPER_USER"), "/api/v1/admin/portfolio/instruments/confirmations", """
                {"instruments": [{"stockCode": "SGB-ALLOTTED", "name": "SGB", "kind": "GOLD_BOND", "identifiers": [], "maturesOn": "2026-06-01"}]}""");
        post(owner, "/api/v1/me/portfolio/movements", """
                {"brokerName": "UPSTOX", "assetType": "GOLD_BOND", "stockCode": "SGB-ALLOTTED", "stockName": "SGB", "isin": "%s",
                 "direction": "CREDIT", "reasonCode": "IPO_CREDIT", "quantity": 1, "movementDate": "2018-06-01",
                 "unitCost": 300000}""".formatted(isinFor("SGB-ALLOTTED")));
        assertThat(JSON.readTree(call(HttpMethod.GET, owner, "/api/v1/me/portfolio/stocks", null).getBody())
                .get(0).get("maturityDate").asString()).isEqualTo("2026-06-01");
        post(owner, "/api/v1/me/portfolio/transaction/v2", """
                {"stockCode": "SGB-ALLOTTED", "stockName": "SGB", "exchangeName": "OFF_EXCHANGE", "brokerName": "UPSTOX",
                 "assetType": "GOLD_BOND", "price": 700000, "quantity": 1, "transactionType": "SELL",
                 "transactionDate": "2026-06-01"}""");
        exchangeSale();
        String draftId = draft();

        // When
        ResponseEntity<String> computed = compute(draftId);

        // Then
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(computed.getBody()).at("/tax/bill/amountInRupees").decimalValue())
                .isEqualByComparingTo(new BigDecimal("91000"));
    }

    @Test
    void compute_whenTheRedemptionsRowHasNoMaturity_expected400NamingTheFact() {
        // Given -- a row written before V19: whether the bond was held till maturity cannot be read
        redemption(null);
        exchangeSale();
        String draftId = draft();

        // When
        ResponseEntity<String> computed = compute(draftId);

        // Then
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(computed.getBody()).get("detail").asString()).contains("capitalgains.matures.on");
    }
}
