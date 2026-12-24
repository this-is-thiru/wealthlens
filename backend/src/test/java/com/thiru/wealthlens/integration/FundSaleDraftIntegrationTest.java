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
 * A draft holding a mutual-fund sale is computed from the fund's registered holdings shares, over the real routes, database and
 * rule packs (W-437a2, D-1073), and refused naming the fund until they are registered.
 *
 * <p>The case is DraftComputationIntegrationTest's T13-1 with the lot an equity-oriented fund's unit (96.5% in listed domestic
 * equity) instead of a share, STT recorded on the sale only: bought 1-4-2024 for 5,00,000, redeemed 1-9-2026 for 16,00,000.
 * Held more than twelve months, so long-term (s.2(101)(b)(iii)); STT paid on the transfer is all s.198(1)(c)(ii) asks of a unit,
 * so the gain is the s.198 part, as T13-1's share's was. By hand, as for T13-1: salary 1,75,000 − 75,000 standard deduction =
 * 1,00,000; the gain 11,00,000 − 1,25,000 exempt = 9,75,000; the 4,00,000 nil slab takes the 1,00,000 salary and 3,00,000 of
 * the gain (s.198 shortfall); 6,75,000 × 12.5% = 84,375; cess 4% = 3,375; bill 87,750. Computed on 6-11-2026.
 */
class FundSaleDraftIntegrationTest extends AbstractIntegrationTest {

    /** The day every computation here is made on. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-11-06T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "fund-seller@example.com";
    private static final String ADMIN = "fund-shares-admin@example.com";
    private static final String FUND = "FLEXI-CAP-GROWTH";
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

    private void fundRedemption() {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId("fund-lot");
        row.setEmail(OWNER);
        row.setAccountHolderId(ownHolderId(OWNER));
        row.setStockCode(FUND);
        row.setAssetType(AssetType.MUTUAL_FUND);
        row.setBuyDate(LocalDate.of(2024, 4, 1));
        row.setSellDate(LocalDate.of(2026, 9, 1));
        row.setBuyQuantity(1.0);
        row.setSellQuantity(1.0);
        row.setCorporateActionAdjustedBuyPrice(500000);
        row.setSellPrice(1600000);
        row.setBuyChargeBreakup(Map.of());
        row.setSellChargeBreakup(Map.of("STT", 1.0));
        row.setBuyBrokerCharges(0.0);
        row.setSellBrokerCharges(1.0);
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        saveTradeOutcome(row);
    }

    private void registerShares() {
        ResponseEntity<String> registered = call(HttpMethod.POST, generateToken(ADMIN, "SUPER_USER"),
                "/api/v1/admin/portfolio/instrument-fund-shares", """
                {"funds": [{"stockCode": "%s", "taxYear": "2026-2027", "listedEquityBasisPoints": 9650,
                  "debtAndMoneyMarketBasisPoints": 350, "exchangeTradedFundUnitsBasisPoints": 0,
                  "exchangeTradedFundEquityBasisPoints": 0, "debtFundUnitsBasisPoints": 0}]}""".formatted(FUND));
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

    @Test
    void compute_whenAnEquityOrientedFundsUnitWasRedeemed_chargesItAsTheListedLongTermPart() {
        // Given
        fundRedemption();
        registerShares();
        String draftId = draft();

        // When
        ResponseEntity<String> computed = compute(draftId);

        // Then
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode view = JSON.readTree(computed.getBody());
        assertThat(view.at("/tax/bill/amountInRupees").decimalValue()).isEqualByComparingTo(new BigDecimal("87750"));
        JsonNode bucket = JSON.readTree(call(HttpMethod.GET, generateToken(OWNER), "/api/v1/me/tax/computations/"
                + view.at("/tax/receipt").asString(), null).getBody()).at("/tax/capitalGainsBuckets/0");
        assertThat(bucket.get("term").asString()).isEqualTo("LONG_TERM");
        assertThat(bucket.get("termRow").asString()).isEqualTo("CG-TERM-UNIT-EQUITY-ORIENTED");
        assertThat(bucket.get("monthsRead").asInt()).isEqualTo(12);
    }

    @Test
    void compute_whenTheFundsSharesAreNotRegistered_expected400NamingTheFundAndYear() {
        // Given
        fundRedemption();
        String draftId = draft();

        // When
        ResponseEntity<String> computed = compute(draftId);

        // Then
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(computed.getBody()).get("detail").asString())
                .contains("The fund " + FUND + " was sold in 2026-2027").contains("not registered");
    }

    /** W-650a: one fund without its shares no longer hides the year's other sales; the draft above still refuses. */
    @Test
    void capitalGains_whenTheFundsSharesAreNotRegistered_showsTheShareAndNamesTheFund() {
        // Given
        fundRedemption();
        shareSale();
        draft();
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();

        // When
        ResponseEntity<String> answered = call(HttpMethod.GET, generateToken(OWNER), "/api/v1/me/tax/profiles/" + profileId
                + "/capital-gains/2026", null);

        // Then
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode view = JSON.readTree(answered.getBody());
        assertThat(view.get("realised")).hasSize(1);
        assertThat(view.at("/realised/0/termRow").asString()).isEqualTo("CG-TERM-LISTED-SECURITY");
        assertThat(view.get("salesWithoutFacts")).hasSize(1);
        assertThat(view.at("/salesWithoutFacts/0/stockCode").asString()).isEqualTo(FUND);
        assertThat(view.at("/salesWithoutFacts/0/soldOn").asString()).isEqualTo("2026-09-01");
    }

    private void shareSale() {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId("share-lot");
        row.setEmail(OWNER);
        row.setAccountHolderId(ownHolderId(OWNER));
        row.setStockCode("SHARE-X");
        row.setAssetType(AssetType.EQUITY);
        row.setBuyDate(LocalDate.of(2024, 4, 1));
        row.setSellDate(LocalDate.of(2026, 9, 1));
        row.setBuyQuantity(1.0);
        row.setSellQuantity(1.0);
        row.setBuyExchangeName("NSE");
        row.setSellExchangeName("NSE");
        row.setCorporateActionAdjustedBuyPrice(100);
        row.setSellPrice(150);
        row.setBuyChargeBreakup(Map.of("STT", 1.0));
        row.setSellChargeBreakup(Map.of("STT", 1.0));
        row.setBuyBrokerCharges(1.0);
        row.setSellBrokerCharges(1.0);
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        saveTradeOutcome(row);
    }
}
