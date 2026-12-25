package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** Charges marked as gaps for want of a scheme profile, settled on the shipped cards and profiles (W-666, W-667). */
class ProfileGapReviewIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String REVIEW = "/api/v1/admin/charges/user-charges/profile-gaps/review";
    private static final String UNKNOWN_FUND = "UNKNOWNFUND";
    /** The schemes whose terms of 2024 are on file. */
    private static final List<String> FUNDS = List.of("ICICIPRUNIFTY50", "ICICIPRUNIFTYIT", "NIPPONNIFTYMIDCAP150", "NAVINIFTYBANK");

    @BeforeEach
    void putTheFundsOnFile() {
        registerIsins(UNKNOWN_FUND);
        registerIsins(FUNDS.toArray(String[]::new));
    }

    @Test
    void tradeV2_whenAFundHasNoProfile_marksItsSaleAndNotItsPurchase() {
        // When
        tradeFund(UNKNOWN_FUND);

        // Then
        JsonNode gaps = json(get("/api/v1/me/charges/user-charges/gaps"));
        assertThat(gaps.size()).as(gaps::toString).isEqualTo(1);
        assertThat(gaps.get(0).get("event").asString()).isEqualTo("SELL");
        assertThat(gaps.get(0).get("resolution").asString()).isEqualTo("NO_INSTRUMENT_PROFILE");
    }

    @Test
    void review_whenRunTwice_settlesWhatIsNoGapLeavesTheRestAndMovesNoAmount() {
        // Given — every charge marked as the earlier release marked it: four funds with terms for the day of the sale, one with none
        FUNDS.forEach(this::tradeFund);
        tradeFund(UNKNOWN_FUND);
        new JdbcTemplate(postgresDataSource).update("UPDATE brokercharges.user_charges SET resolution = 'NO_INSTRUMENT_PROFILE', instrument_id = NULL");
        String holdings = get("/api/v1/me/portfolio/stocks").getBody();
        JsonNode totals = json(get("/api/v1/me/charges/user-charges/totals"));

        // When
        JsonNode first = json(call(HttpMethod.POST, REVIEW, admin(), null));
        JsonNode second = json(call(HttpMethod.POST, REVIEW, admin(), null));

        // Then — five purchases and four sales
        assertThat(first.get("settled").asInt()).as(first::toString).isEqualTo(9);
        assertThat(first.get("left").size()).isEqualTo(1);
        assertThat(first.get("left").get(0).get("stockCode").asString()).isEqualTo(UNKNOWN_FUND);
        assertThat(first.get("left").get(0).get("reason").asString()).isEqualTo("STILL_A_GAP");
        assertThat(second.get("settled").asInt()).isZero();
        assertThat(second.get("left")).isEqualTo(first.get("left"));
        assertThat(json(get("/api/v1/me/charges/user-charges/gaps")).size()).isEqualTo(1);
        // A holding shows its charges' resolution, and that alone may differ
        assertThat(get("/api/v1/me/portfolio/stocks").getBody()).isEqualTo(holdings.replace("NO_INSTRUMENT_PROFILE", "RESOLVED"));
        JsonNode totalsAfter = json(get("/api/v1/me/charges/user-charges/totals"));
        assertThat(totalsAfter.get("totalCharges")).isEqualTo(totals.get("totalCharges"));
        assertThat(totalsAfter.get("byCode")).isEqualTo(totals.get("byCode"));
    }

    /** 90 units bought at ₹100 in September 2023 and 60 sold at ₹120 a year later, both too small for a rupee of duty or tax. */
    private void tradeFund(String stockCode) {
        for (Map<String, Object> body : List.of(trade(stockCode, "DELIVERY", "BUY", 90, 100, "2023-09-12"),
                trade(stockCode, "DELIVERY", "SELL", 60, 120, "2024-09-19"))) {
            body.put("assetType", "MUTUAL_FUND");
            body.put("brokerName", "UPSTOX");
            body.remove("segment");
            ResponseEntity<String> answer = tradeV2(body);
            assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        }
    }
}
