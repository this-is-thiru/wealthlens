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
 * A draft holding a listed bond's exchange sale and an unlisted bond's redemption is computed over the real routes, database and
 * rule packs from the bonds' registered facts (W-437c, D-1088); and refused, naming the bond, until its facts are registered.
 *
 * <p>By hand, TY 2026-27, an individual, the default regime, computed on 6-11-2026. Salary 1,75,000 − 75,000 standard deduction
 * = 1,00,000. The listed bond: bought 1-6-2024 for 5,00,000, sold on NSE 1-7-2026 for 15,00,000 — more than twelve months
 * (s.2(101)(b)(i)), so the long-term gain of 10,00,000 is the s.197 part. The unlisted bond: bought 1-4-2021 for 3,00,000, redeemed
 * off-exchange 1-6-2026 for 5,00,000 — short-term whatever its holding (s.76(2)(b)): 2,00,000 at the slab rates. Slab income
 * 3,00,000 is inside the 4,00,000 nil band, so no slab tax and no rebate (s.156(3)); the unused 1,00,000 of the band takes as much
 * of the long-term gain; 9,00,000 × 12.5% (s.197(1)(b)) = 1,12,500; cess 4% = 4,500; bill 1,17,000.
 */
class BondSaleDraftIntegrationTest extends AbstractIntegrationTest {

    /** The day every computation here is made on. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-11-06T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "bond-holder@example.com";
    private static final String ADMIN = "bond-facts-admin@example.com";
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

    /** One disposal of a bond, at no charge: bought and sold on the dates, at the prices, sold on {@code soldOn}. */
    private void disposal(String stockCode, String soldOn, LocalDate[] dates, double[] prices) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(stockCode);
        row.setEmail(OWNER);
        row.setAccountHolderId(ownHolderId(OWNER));
        row.setStockCode(stockCode);
        row.setAssetType(AssetType.BOND);
        row.setSellExchangeName(soldOn);
        row.setBuyDate(dates[0]);
        row.setSellDate(dates[1]);
        row.setBuyQuantity(1.0);
        row.setSellQuantity(1.0);
        row.setCorporateActionAdjustedBuyPrice(prices[0]);
        row.setSellPrice(prices[1]);
        row.setBuyChargeBreakup(Map.of());
        row.setSellChargeBreakup(Map.of());
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        saveTradeOutcome(row);
    }

    private void sales() {
        disposal("LISTED-NCD", "NSE", new LocalDate[] {LocalDate.of(2024, 6, 1), LocalDate.of(2026, 7, 1)},
                new double[] {500000, 1500000});
        disposal("UNLISTED-DEB", "OFF_EXCHANGE", new LocalDate[] {LocalDate.of(2021, 4, 1), LocalDate.of(2026, 6, 1)},
                new double[] {300000, 500000});
    }

    private void registerFacts() {
        ResponseEntity<String> registered = call(HttpMethod.POST, generateToken(ADMIN, "SUPER_USER"),
                "/api/v1/admin/portfolio/instruments/confirmations", """
                {"instruments": [{"stockCode": "LISTED-NCD", "name": "Listed debenture", "kind": "BOND", "identifiers": [{"kind": "ISIN", "value": "%s"}],
                    "bondFacts": {"listed": true, "marketLinked": false}},
                  {"stockCode": "UNLISTED-DEB", "name": "Unlisted debenture", "kind": "BOND", "identifiers": [{"kind": "ISIN", "value": "%s"}],
                    "bondFacts": {"listed": false, "marketLinked": false}}]}""".formatted(isinFor("LISTED-NCD"), isinFor("UNLISTED-DEB")));
        assertThat(registered.getStatusCode()).as(registered.getBody()).isEqualTo(HttpStatus.OK);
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

    private static JsonNode bucketWithRow(JsonNode buckets, String row) {
        return StreamSupport.stream(buckets.spliterator(), false)
                .filter(bucket -> bucket.hasNonNull("termRow") && bucket.get("termRow").asString().equals(row))
                .findFirst().orElseThrow(() -> new AssertionError("No bucket has termRow " + row + ": " + buckets));
    }

    @Test
    void compute_whenAListedBondIsSoldAndAnUnlistedOneRedeemed_chargesEachByItsFacts() {
        // Given
        sales();
        registerFacts();
        String draftId = draft();

        // When
        ResponseEntity<String> computed = compute(draftId);

        // Then
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode view = JSON.readTree(computed.getBody());
        assertThat(view.at("/tax/bill/amountInRupees").decimalValue()).isEqualByComparingTo(new BigDecimal("117000"));
        JsonNode buckets = JSON.readTree(call(HttpMethod.GET, generateToken(OWNER), "/api/v1/me/tax/computations/"
                + view.at("/tax/receipt").asString(), null).getBody()).at("/tax/capitalGainsBuckets");
        assertThat(buckets).hasSize(2);
        assertThat(bucketWithRow(buckets, "CG-TERM-BOND-LISTED").get("term").asString()).isEqualTo("LONG_TERM");
        assertThat(bucketWithRow(buckets, "CG-TERM-BOND-UNLISTED").get("term").asString()).isEqualTo("SHORT_TERM");
    }

    @Test
    void compute_whenABondsFactsAreNotRegistered_expected400NamingTheBond() {
        // Given
        sales();
        String draftId = draft();

        // When
        ResponseEntity<String> computed = compute(draftId);

        // Then
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(computed.getBody()).get("detail").asString()).contains("The bond").contains("facts are not registered");
    }
}
