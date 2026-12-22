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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * The house-reinvestment exemption and its charge-back entered in a draft over HTTP and priced by the shipped pipeline
 * (W-088i8, D-1206): a draft's PATCH carries both lists to the engine, the way {@code DraftComputationIntegrationTest}'s
 * T13-1 case carries the rest; that class is at the file-length limit, so these cases and the helpers they need stand
 * here. Computed on the same fixed day, 6-11-2026.
 */
class HouseReinvestmentDraftIntegrationTest extends AbstractIntegrationTest {

    /** The day every computation here is made on. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-11-06T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "computer@example.com";
    private static final String REGIME = "{\"regime\": \"NEW_TAX_REGIME\"}";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ENTRIES = """
            [{"op": "add", "path": "/entered/employments/-", "value": {
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 175000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
             {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"},
             {"op": "replace", "path": "/filing/taxAtSource", "value": {"amountInRupees": %s}}]""";

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Test
    void compute_whenAHouseIsBoughtWithTheGain_exemptsTheCostsShare() {
        // Given — T13-1's 11,00,000 gain on a consideration of 16,00,000, and a house bought 15-1-2027 for 8,00,000 (W-088i8):
        // 11,00,000 × 8,00,000 / 16,00,000 = 5,50,000 exempt, 5,50,000 charged; 3,00,000 of the nil band → 2,50,000; above
        // 1,25,000 is 1,25,000; at 12.5 % 15,625; cess 625
        listedEquitySale();
        String draftId = draft(true, "0");
        String house = "[{\"op\": \"add\", \"path\": \"/entered/houseReinvestments/-\", \"value\": {\"transferDate\": \"2026-09-01\","
                + " \"newAssetOn\": \"2027-01-15\", \"constructed\": false, \"newAssetCost\": " + money("800000")
                + ", \"otherHousesOwned\": 0, \"otherHousesAcquired\": 0}}]";

        // When
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, house, "\"rev-1\"");

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(rupees(compute(draftId), "bill")).isEqualByComparingTo("16250");
    }

    @Test
    void compute_whenAnEarlierYearsHouseExemptionIsChargedBack_chargesItAsALongTermGain() {
        // Given — salary leaving 1,00,000, and 40,00,000 an earlier year left uncharged for a house (transfer 1-9-2025, house
        // 1-12-2025) charged back by another house bought 15-1-2027, within two years of the transfer (2025 s.86(6);
        // W-088i8): 3,00,000 of the nil band → 37,00,000; above 1,25,000 is 35,75,000; at 12.5 % 4,46,875; no rebate or
        // surcharge at 41,00,000; cess 17,875
        String draftId = draft(false, "0");
        String chargeBack = "[{\"op\": \"add\", \"path\": \"/entered/houseReinvestmentChargeBacks/-\", \"value\": {"
                + "\"transferDate\": \"2025-09-01\", \"newAssetOn\": \"2025-12-01\", \"event\": \"OTHER_HOUSE_PURCHASED\","
                + " \"eventOn\": \"2027-01-15\", \"notCharged\": " + money("4000000") + ", \"assetKind\": \"EQUITY\","
                + " \"sttOnAcquisition\": \"PAID\", \"sttOnTransfer\": \"PAID\", \"acquisitionMode\": \"PURCHASE\"}}]";

        // When
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, chargeBack, "\"rev-1\"");

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(rupees(compute(draftId), "bill")).isEqualByComparingTo("464750");
    }

    @ParameterizedTest(name = "{0} spent, {1} deposited on {2}: {3}")
    @CsvSource({"0, 800000, 2027-07-31, 16250", "400000, 400000, 2027-07-01, 16250", "0, 800000, 2027-08-05, 87750"})
    void compute_whenMoneyIsDepositedForAHouse_countsItOnlyByTheDueDate(String spent, String deposited, String on, String bill) {
        // Given — T13-1's gain and no house yet (W-088i2): 8,00,000 counted by the due date, 31-7-2027, exempts 5,50,000 as a
        // house of that cost does; after it nothing: 11,00,000 less 3,00,000 of the nil band and 1,25,000 is 6,75,000; at
        // 12.5 % 84,375; cess 3,375
        listedEquitySale();
        String draftId = draft(true, "0");
        String house = "[{\"op\": \"add\", \"path\": \"/entered/houseReinvestments/-\", \"value\": {\"transferDate\": \"2026-09-01\","
                + " \"constructed\": false, \"newAssetCost\": " + money(spent) + ", \"otherHousesOwned\": 0,"
                + " \"otherHousesAcquired\": 0, \"deposits\": [{\"depositedOn\": \"" + on + "\", \"amount\": "
                + money(deposited) + "}]}}]";

        // When
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, house, "\"rev-1\"");

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(rupees(compute(draftId), "bill")).isEqualByComparingTo(bill);
    }

    @Test
    void compute_whenADepositIsNotWhollyUsed_chargesTheUnusedShare() {
        // Given — salary leaving 1,00,000, and 40,00,000 not charged for a sale of 1-9-2023 (80,00,000 gained on 1,20,00,000,
        // 60,00,000 deposited), 45,00,000 used: 10,00,000 charged (2025 s.86(4); W-088i2); less 3,00,000 of the nil band
        // and 1,25,000 is 5,75,000; at 12.5 % 71,875; cess 2,875
        String draftId = draft(false, "0");
        String unused = "[{\"op\": \"add\", \"path\": \"/entered/houseReinvestmentChargeBacks/-\", \"value\": {"
                + "\"transferDate\": \"2023-09-01\", \"event\": \"DEPOSIT_PERIOD_ENDED\", \"eventOn\": \"2026-09-01\","
                + " \"notCharged\": " + money("4000000") + ", \"assetKind\": \"EQUITY\", \"sttOnAcquisition\": \"PAID\","
                + " \"sttOnTransfer\": \"PAID\", \"acquisitionMode\": \"PURCHASE\", \"depositUse\": {\"gain\": "
                + money("8000000") + ", \"netConsideration\": " + money("12000000") + ", \"utilised\": "
                + money("4500000") + "}}}]";

        // When
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, unused, "\"rev-1\"");

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(rupees(compute(draftId), "bill")).isEqualByComparingTo("74750");
    }

    private ResponseEntity<String> call(HttpMethod method, String caller, String path, String body, String ifMatch) {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    /** A profile and its empty draft for TY 2026-27; the draft's id. */
    private String blankDraft(boolean namesOwnHolder) {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": %s}""".formatted(namesOwnHolder ? "\"" + ownHolderId(OWNER) + "\"" : "null"), null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        return filingDraftRepository.findAll().getFirst().getId();
    }

    private String draft(boolean namesOwnHolder, String taxAtSource) {
        String draftId = blankDraft(namesOwnHolder);
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, ENTRIES.formatted(taxAtSource),
                "\"rev-0\"");
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.OK);
        return draftId;
    }

    /** T13-1's lot: bought 1-4-2024 for 5,00,000, sold on NSE on 1-9-2026 for 16,00,000, STT paid both sides. */
    private void listedEquitySale() {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId("t13-lot");
        row.setEmail(OWNER);
        row.setAccountHolderId(ownHolderId(OWNER));
        row.setStockCode("INFY");
        row.setAssetType(AssetType.EQUITY);
        row.setBuyDate(LocalDate.of(2024, 4, 1));
        row.setSellDate(LocalDate.of(2026, 9, 1));
        row.setBuyQuantity(1.0);
        row.setSellQuantity(1.0);
        row.setCorporateActionAdjustedBuyPrice(500000);
        row.setSellPrice(1600000);
        row.setBuyChargeBreakup(Map.of("STT", 1.0));
        row.setSellChargeBreakup(Map.of("STT", 1.0));
        row.setBuyBrokerCharges(1.0);
        row.setSellBrokerCharges(1.0);
        row.setSellExchangeName("NSE");
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        saveTradeOutcome(row);
    }

    private JsonNode compute(String draftId) {
        ResponseEntity<String> computed = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compute", REGIME, null);
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(computed.getBody());
    }

    private static String money(String rupees) {
        return "{\"amountInRupees\": " + rupees + "}";
    }

    private static BigDecimal rupees(JsonNode view, String figure) {
        return view.at("/tax/" + figure + "/amountInRupees").decimalValue();
    }
}
