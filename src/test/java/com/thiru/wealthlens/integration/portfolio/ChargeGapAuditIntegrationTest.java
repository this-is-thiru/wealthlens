package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertBreakdown;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The W-264b scenarios that passed and that {@link ChargesIntegrationTest} does not already show (D-611 C2a). Every
 * expected amount is worked by hand in {@code docs/modules/charges.md} §5 from the shipped
 * cards: Zerodha's equity cards (brokerage, exchange, IPFT, DP) and the statutory ones (STT, SEBI fee, stamp duty,
 * GST on the taxable lines after each is rounded).
 */
class ChargeGapAuditIntegrationTest extends AbstractChargeAuditIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY", "TCS");
        registerIsins(AssetType.MUTUAL_FUND, "PARAGPARIKHFLEXICAP", "UNKNOWNFUND");
    }

    @Test
    void simulate_whenADeliveryBuyIsPricedOnTheShippedCards_matchesTheHandComputation() {
        // Given -- 10 at ₹1,000 on 10 Jun 2025: turnover ₹10,000
        Map<String, Object> buy = simulation("DELIVERY", "BUY", 10, 1000, "2025-06-10");

        // When
        JsonNode breakdown = json(simulate(buy));

        // Then -- STT 0.1 % to the rupee 10, exchange 0.297 → 0.30, SEBI and IPFT 0.01 each, stamp 1.5 → 2,
        // GST 18 % of 0.32 = 0.0576 → 0.06
        Map<String, Double> expected = new LinkedHashMap<>();
        expected.put("BROKERAGE", 0.0);
        expected.put("STT", 10.0);
        expected.put("EXCHANGE_TXN", 0.30);
        expected.put("SEBI_FEE", 0.01);
        expected.put("IPFT", 0.01);
        expected.put("STAMP_DUTY", 2.0);
        expected.put("GST", 0.06);
        assertBreakdown(expected, amounts(breakdown));
        assertMoney(12.38, breakdown.get("totalCharges").asDouble());
    }

    @Test
    void simulate_whenADeliverySaleIsPricedOnTheShippedCards_addsDpAndItsGst() {
        // Given -- 10 at ₹1,100 on 10 Jul 2025: turnover ₹11,000
        Map<String, Object> sale = simulation("DELIVERY", "SELL", 10, 1100, "2025-07-10");

        // When
        JsonNode breakdown = json(simulate(sale));

        // Then -- STT 11, exchange 0.3267 → 0.33, SEBI and IPFT 0.011 → 0.01, DP 13, no stamp on a sale,
        // GST 18 % of 13.35 = 2.403 → 2.40
        Map<String, Double> expected = new LinkedHashMap<>();
        expected.put("BROKERAGE", 0.0);
        expected.put("STT", 11.0);
        expected.put("EXCHANGE_TXN", 0.33);
        expected.put("SEBI_FEE", 0.01);
        expected.put("IPFT", 0.01);
        expected.put("DP", 13.0);
        expected.put("GST", 2.40);
        assertBreakdown(expected, amounts(breakdown));
        assertMoney(26.75, breakdown.get("totalCharges").asDouble());
    }

    @Test
    void simulate_onTheLastAndFirstDayOfTwoCards_eachDayIsPricedByItsOwnCard() {
        // When -- ZERODHA_EQ_DELIVERY_2025_04 ends 28 Feb 2026, ZERODHA_EQ_DELIVERY_2026_03 starts 1 Mar 2026
        JsonNode lastDay = json(simulate(simulation("DELIVERY", "BUY", 10, 1000, "2026-02-28")));
        JsonNode firstDay = json(simulate(simulation("DELIVERY", "BUY", 10, 1000, "2026-03-01")));

        // Then -- the end date is inside its card; the new card's exchange rate 0.0030699 % gives 0.30699 → 0.31
        assertEquals("ZERODHA_EQ_DELIVERY_2025_04", lastDay.get("scheduleCode").asString());
        assertEquals("ZERODHA_EQ_DELIVERY_2026_03", firstDay.get("scheduleCode").asString());
        assertMoney(0.31, amounts(firstDay).get("EXCHANGE_TXN"));
    }

    @Test
    void simulate_whenACardIsScopedToTheTradesExchange_itOutranksTheBrokersGeneralCard() {
        // Given -- a Zerodha delivery card for NSE only, flat brokerage ₹5
        Map<String, Object> card = new HashMap<>();
        card.put("scheduleCode", "AUDIT_ZERODHA_NSE");
        card.put("brokerName", "ZERODHA");
        card.put("assetType", "EQUITY");
        card.put("segment", "DELIVERY");
        card.put("exchange", "NSE");
        card.put("startDate", "2025-04-01");
        card.put("status", "ACTIVE");
        card.put("requiresInstrumentProfile", false);
        card.put("rules", List.of(flatBrokerage(5.0)));
        assertEquals(200, call(HttpMethod.POST, "/api/v1/admin/charges/charge-schedules", admin(), card).getStatusCode().value());
        Map<String, Object> unnamed = simulation("DELIVERY", "BUY", 10, 1000, "2025-06-10");
        Map<String, Object> onNse = new HashMap<>(unnamed);
        onNse.put("exchange", "NSE");
        Map<String, Object> onBse = new HashMap<>(onNse);
        onBse.put("exchange", "BSE");

        // When
        JsonNode nse = json(simulate(onNse));
        JsonNode bse = json(simulate(onBse));
        JsonNode general = json(simulate(unnamed));

        // Then -- NSE: brokerage 5 and GST 18 % of 5.01 = 0.9018 → 0.90; BSE: its own shipped card, 0.00375 % of 10,000 = 0.375
        // → 0.38 (W-208); a trade naming no exchange: the general card
        assertEquals("AUDIT_ZERODHA_NSE", nse.get("scheduleCode").asString());
        assertMoney(5.0, amounts(nse).get("BROKERAGE"));
        assertMoney(0.90, amounts(nse).get("GST"));
        assertEquals("ZERODHA_BSE_EQ_DELIVERY_2025_04", bse.get("scheduleCode").asString());
        assertMoney(0.38, amounts(bse).get("EXCHANGE_TXN"));
        assertEquals("ZERODHA_EQ_DELIVERY_2025_04", general.get("scheduleCode").asString());
    }

    @Test
    void tradeV2_whenTheTradeIsIntraday_isRecordedOnTheIntradayCardAndCostsItsComputedCharges() {
        // Given -- 10 at ₹1,000 intraday: brokerage min(0.03 % = 3.00, 20) = 3.00, exchange 0.30, SEBI and IPFT
        // 0.01, stamp 0.003 % = 0.3 → 0, GST 18 % of 3.32 = 0.5976 → 0.60
        assertEquals(200, tradeV2(trade("TCS", "INTRADAY", "BUY", 10, 1000, "2025-06-10")).getStatusCode().value());

        // When
        JsonNode recorded = json(get("/api/v1/me/charges/user-charges")).get("content").get(0);
        JsonNode lot = json(get("/api/v1/me/portfolio/stocks")).get(0);

        // Then -- recorded on the intraday card, and with authoritative on the lot costs the computed ₹3.92
        assertEquals("ZERODHA_EQ_INTRADAY_2025_04", recorded.get("scheduleCode").asString());
        assertMoney(3.92, recorded.get("totalCharges").asDouble());
        assertMoney(3.92, lot.get("brokerCharges").asDouble());
    }

    @Test
    void imposeAmc_onTheShippedMaintenanceCard_billsItsFeeWithGstOnce() {
        // Given -- a Zerodha account billed annually; the card's AMC is ₹300 and the statutory card adds GST 18 %
        Map<String, Object> account = new HashMap<>();
        account.put("brokerName", "ZERODHA");
        account.put("dematAccountId", "1208160000000009");
        account.put("openedOn", "2025-04-01");
        account.put("amcFrequency", "ANNUALLY");
        account.put("status", "ACTIVE");
        assertEquals(200, call(HttpMethod.POST, "/api/v1/me/charges/charge-accounts", generateToken(EMAIL), account)
                .getStatusCode().value());
        String cycle = "/api/v1/admin/charges/amc/impose?frequency=ANNUALLY&billedThrough=2026-03-31";

        JsonNode due = json(call(HttpMethod.GET, cycle.replace("amc/impose", "charge-accounts/due"), admin(), null));

        // When
        int billed = json(call(HttpMethod.POST, cycle, admin(), null)).size();
        int billedAgain = json(call(HttpMethod.POST, cycle, admin(), null)).size();

        // Then -- 300 + 54 = ₹354, and the second run bills nobody
        JsonNode charge = json(get("/api/v1/me/charges/user-charges")).get("content").get(0);
        assertEquals(1, billed);
        assertEquals(0, billedAgain);
        // the due list said so before the run (W-754)
        assertEquals(1, due.size());
        assertMoney(354.0, due.get(0).get("nextFee").get("amount").asDouble());
        assertEquals("2026-03-31", due.get(0).get("nextFee").get("billedThrough").asString());
        assertMoney(354.0, charge.get("totalCharges").asDouble());
    }

    @Test
    void simulate_whenNoBrokerCardCoversTheDate_isNotReportedAsResolved() {
        // Given -- the open Zerodha delivery card closed on 1 Jul 2026 with no successor
        call(HttpMethod.PATCH, "/api/v1/admin/charges/charge-schedules/ZERODHA_EQ_DELIVERY_2026_06/close?endDate=2026-07-01", admin(), null);

        // When -- a delivery buy on 1 Aug 2026
        JsonNode breakdown = json(simulate(simulation("DELIVERY", "BUY", 10, 1000, "2026-08-01")));

        // Then -- the maintenance card, which bills AMC cycles only, does not stand in for it (W-304, G-1)
        assertEquals("NO_SCHEDULE", breakdown.get("resolution").asString(), breakdown.toString());
        assertEquals(Map.of(), amounts(breakdown));
    }

    @Test
    void tradeV2_whenNoBrokerCardCoversTheDate_isListedAsAGap() {
        // Given -- the open Zerodha delivery card closed on 1 Jul 2026 with no successor
        call(HttpMethod.PATCH, "/api/v1/admin/charges/charge-schedules/ZERODHA_EQ_DELIVERY_2026_06/close?endDate=2026-07-01", admin(), null);
        assertEquals(200, tradeV2(trade("TCS", "DELIVERY", "BUY", 10, 1000, "2026-08-01")).getStatusCode().value());

        // When
        JsonNode gaps = json(get("/api/v1/me/charges/user-charges/gaps"));

        // Then
        assertEquals(1, gaps.size(), gaps.toString());
        assertEquals("NO_SCHEDULE", gaps.get(0).get("resolution").asString());
    }

    @Test
    void simulate_whenNoStatutoryCardCoversTheDate_isReportedAsMissingTheLaw() {
        // Given -- the statutory delivery card closed on 1 Jul 2026 with no successor; the account card, GST on AMC
        // cycles only, is still open
        call(HttpMethod.PATCH, "/api/v1/admin/charges/charge-schedules/STATUTORY_EQ_DELIVERY_2025_04/close?endDate=2026-07-01", admin(),
                null);

        // When -- a delivery buy on 1 Aug 2026
        JsonNode breakdown = json(simulate(simulation("DELIVERY", "BUY", 10, 1000, "2026-08-01")));

        // Then -- the broker's card prices its lines; the law's are reported missing, not charged as nil
        assertEquals("NO_STATUTORY_SCHEDULE", breakdown.get("resolution").asString(), breakdown.toString());
        assertEquals("ZERODHA_EQ_DELIVERY_2026_06", breakdown.get("scheduleCode").asString());
        assertFalse(amounts(breakdown).containsKey("STT"), breakdown.toString());
    }

    @Test
    void totals_whenTwoTradesWereCharged_addsThemAndNarrowsByDate() {
        // Given -- the buy and the sale worked by hand above, 12.38 and 26.75
        assertEquals(200, tradeV2(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10")).getStatusCode().value());
        assertEquals(200, tradeV2(trade("INFY", "DELIVERY", "SELL", 10, 1100, "2025-07-10")).getStatusCode().value());

        // When
        JsonNode all = json(get("/api/v1/me/charges/user-charges/totals"));
        JsonNode june = json(get("/api/v1/me/charges/user-charges/totals?from=2025-06-01&to=2025-06-30&assetType=EQUITY"));

        // Then -- STT 10 + 11
        assertEquals(2, all.get("charges").asInt(), all.toString());
        assertMoney(39.13, all.get("totalCharges").asDouble());
        assertEquals("STT", all.get("byCode").get(0).get("code").asString());
        assertEquals("STATUTORY", all.get("byCode").get(0).get("category").asString());
        assertMoney(21.0, all.get("byCode").get(0).get("amount").asDouble());
        assertEquals(1, june.get("charges").asInt(), june.toString());
        assertMoney(12.38, june.get("totalCharges").asDouble());
    }

    @Test
    void history_whenTheRangeStartsAfterItEnds_answers400NamingBothDates() {
        // When
        ResponseEntity<String> response = get("/api/v1/me/charges/user-charges?from=2026-01-01&to=2025-01-01");

        // Then
        assertEquals(400, response.getStatusCode().value());
        assertEquals("Date range starts after it ends: 2026-01-01 is after 2025-01-01",
                json(response).get("detail").asString());
    }

    @Test
    void tradeV2_whenAFundIsRedeemedInsideItsExitLoadWindow_chargesTheLoadOnTheRedemptionValue() {
        // Given -- 60 units bought 10 Apr 2025 and 40 bought 10 Jun 2025, both at ₹100; 100 redeemed at ₹110 on
        // 1 May 2026 (W-264b G-2, W-303)
        tradeV2(fund("BUY", 60, 100, "2025-04-10"));
        tradeV2(fund("BUY", 40, 100, "2025-06-10"));
        assertEquals(200, tradeV2(fund("SELL", 100, 110, "2026-05-01")).getStatusCode().value());

        // When
        JsonNode sale = null;
        for (JsonNode row : json(get("/api/v1/me/charges/user-charges")).get("content")) {
            if ("SELL".equals(row.get("event").asString())) {
                sale = row;
            }
        }

        // Then -- a tenth of each purchase goes free (W-303b): the 386-day lot pays 1 % of 54 × ₹110 = ₹59.40, the 325-day
        // lot 2 % of 36 × ₹110 = ₹79.20, on the redemption value (PRD §4.4, docs/modules/charges.md §10), not the cost
        assertMoney(138.60, amounts(sale).get("EXIT_LOAD"));
    }

    @Test
    void tradeV2_whenAFundHeldUnderTheHoldersOwnCodeIsRegisteredByIsin_chargesTheShippedProfilesExitLoad() {
        // Given -- the same fund under a code of the person's own; the shipped profile carries ISIN INF879O01027 (W-452, D-1186)
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", "ISIN");
        alias.put("brokerName", null);
        alias.put("value", "INF879O01027");
        alias.put("stockCode", "MY_FLEXI_CAP");
        putOnFile("MY_FLEXI_CAP", AssetType.MUTUAL_FUND);
        putOnFile(List.of(alias));
        tradeV2(fund("MY_FLEXI_CAP", "BUY", 40, 100, "2025-06-10"));
        assertEquals(200, tradeV2(fund("MY_FLEXI_CAP", "SELL", 40, 110, "2026-05-01")).getStatusCode().value());

        // When
        JsonNode sale = null;
        for (JsonNode row : json(get("/api/v1/me/charges/user-charges")).get("content")) {
            if ("SELL".equals(row.get("event").asString())) {
                sale = row;
            }
        }

        // Then -- held 325 days, inside the year: 2 % of 36 × ₹110 = ₹79.20, as for the profile's own code above
        assertMoney(79.20, amounts(sale).get("EXIT_LOAD"));
    }

    @Test
    void tradeV2_whenAFundHasNoProfile_marksItsSaleAndNotItsPurchase() {
        // Given -- a fund whose terms are not on file (W-666)
        assertEquals(200, tradeV2(fund("UNKNOWNFUND", "BUY", 90, 100, "2023-09-12")).getStatusCode().value());

        // When
        assertEquals(200, tradeV2(fund("UNKNOWNFUND", "SELL", 60, 120, "2024-09-19")).getStatusCode().value());

        // Then -- a purchase bears no charge of the fund's own; the sale may bear an exit load nobody can work out
        JsonNode gaps = json(get("/api/v1/me/charges/user-charges/gaps"));
        assertEquals(1, gaps.size(), gaps::toString);
        assertEquals("SELL", gaps.get(0).get("event").asString());
        assertEquals("NO_INSTRUMENT_PROFILE", gaps.get(0).get("resolution").asString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void previewPublish_whenACardIsOpen_namesTheCardThePublishThenCloses() {
        // Given -- the open Zerodha delivery card again, under a new code from 1 Jan 2027 (W-759)
        String cards = "/api/v1/me/charges/charge-schedules/";
        String onFile = cards + "ZERODHA_EQ_DELIVERY_2026_06";
        String publish = "/api/v1/admin/charges/charge-schedules";
        Map<String, Object> next = JsonMapper.builder().build()
                .readValue(call(HttpMethod.GET, onFile, admin(), null).getBody(), LinkedHashMap.class);
        next.put("scheduleCode", "ZERODHA_EQ_DELIVERY_2027_01");
        next.put("startDate", "2027-01-01");

        // When
        ResponseEntity<String> preview = call(HttpMethod.POST, publish + "/preview", admin(), next);

        // Then -- nothing is written until the publish, which closes the old card on the day named
        assertEquals(200, preview.getStatusCode().value(), preview.getBody());
        assertEquals("ZERODHA_EQ_DELIVERY_2026_06", json(preview).at("/closes/scheduleCode").asString());
        assertEquals("2026-12-31", json(preview).get("closesOn").asString());
        assertTrue(json(call(HttpMethod.GET, onFile, admin(), null)).path("endDate").isNull());
        assertEquals(400, call(HttpMethod.GET, cards + "ZERODHA_EQ_DELIVERY_2027_01", admin(), null).getStatusCode().value());
        assertEquals(403, call(HttpMethod.POST, publish + "/preview", generateToken(EMAIL), next).getStatusCode().value());
        assertEquals(200, call(HttpMethod.POST, publish, admin(), next).getStatusCode().value());
        assertEquals("2026-12-31", json(call(HttpMethod.GET, onFile, admin(), null)).get("endDate").asString());
    }

    @Test
    void drift_whenAStoredCardWasEdited_givesBothValuesOfTheField() {
        // Given -- the source of one stored card moved (W-830)
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.charge_schedules SET source_url = 'https://edited.test'"
                + " WHERE schedule_code = 'ZERODHA_EQ_DELIVERY_2025_04'");

        // When
        JsonNode drift = json(call(HttpMethod.GET, "/api/v1/admin/charges/charge-schedules/drift", admin(), null));

        // Then
        assertEquals(1, drift.size(), drift::toString);
        assertEquals("sourceUrl", drift.get(0).at("/differences/0/field").asString());
        assertEquals("https://edited.test", drift.get(0).at("/differences/0/stored").asString());
        assertEquals("https://zerodha.com/charges", drift.get(0).at("/differences/0/shipped").asString());
    }

    private static Map<String, Object> fund(String side, double quantity, double price, String date) {
        return fund("PARAGPARIKHFLEXICAP", side, quantity, price, date);
    }

    private static Map<String, Object> fund(String stockCode, String side, double quantity, double price, String date) {
        Map<String, Object> body = trade(stockCode, "DELIVERY", side, quantity, price, date);
        body.put("assetType", "MUTUAL_FUND");
        body.remove("segment");
        return body;
    }
}
