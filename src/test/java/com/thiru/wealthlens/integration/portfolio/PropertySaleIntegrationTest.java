package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsBucket;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PaymentMode;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A property sale over HTTP and into PostgreSQL (W-088g9, D-434): one {@code trade_outcomes} row the capital-gains summary
 * reads with its expenses by code, nothing written for a broker trade, a repeat and a malformed sale refused, the row
 * safe for the other readers of that collection, and cleared with the user's records.
 */
class PropertySaleIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "plotowner@example.com";

    private static final String SALE = """
            {
              "propertyName": "Plot 7",
              "acquiredOn": "2015-06-01",
              "costRupees": 4000000,
              "acquisitionExpenses": {"STAMP_DUTY": 280000, "REGISTRATION": 40000, "BROKERAGE": 40000},
              "transferredOn": "2025-09-01",
              "considerationRupees": 10000000,
              "stampDutyValueRupees": 10500000,
              "transferExpenses": {"BROKERAGE": 100000, "LEGAL_FEE": 20000}
            }""";

    @Autowired
    private CapitalGainsSummaryService capitalGainsSummaryService;

    private ResponseSpec post(String email, String body) {
        return client.post().uri("/api/v1/me/portfolio/properties/sales").header("Authorization", "Bearer " + generateToken(email))
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
    }

    private ResponseSpec post(String body) {
        return post(EMAIL, body);
    }

    private List<TradeOutcomeEntity> rows() {
        return tradeOutcomeRepository.findByEmail(EMAIL);
    }

    @Test
    void recordSale_whenNoToken_expected401AndNothingWritten() {
        // When — no Authorization header at all (W-358a: the route was public while AuthConfig's fallback was permitAll)
        client.post().uri("/api/v1/me/portfolio/properties/sales").contentType(MediaType.APPLICATION_JSON).body(SALE).exchange()
                .expectStatus().isEqualTo(401);

        // Then
        assertTrue(rows().isEmpty());
    }

    @Test
    void recordSale_whenWellFormed_expected200AndOneRowTheSummaryReads() {
        // When
        post(SALE).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Property sale recorded: Plot 7"));

        // Then — one row as stored, read back
        List<TradeOutcomeEntity> rows = rows();
        assertEquals(1, rows.size());
        assertEquals(AssetType.LAND_OR_BUILDING, rows.getFirst().getAssetType());
        assertEquals(LocalDate.of(2025, 9, 1), rows.getFirst().getSellDate());
        assertEquals("2025-2026", rows.getFirst().getFinancialYear());

        // Then — the summary's one bucket carries the facts and both breakdowns; a gain is the tax side's to compute
        CapitalGainsSummary summary = capitalGainsSummaryService.summaryFor(EMAIL, "2025-2026", ownTrades(EMAIL));
        assertEquals(1, summary.buckets().size());
        CapitalGainsBucket bucket = summary.buckets().getFirst();
        assertEquals(AssetType.LAND_OR_BUILDING, bucket.assetType());
        assertEquals(LocalDate.of(2015, 6, 1), bucket.acquiredOn());
        MoneyAssert.assertMoney(10000000, bucket.amounts().considerationRupees());
        MoneyAssert.assertMoney(10500000, bucket.stampDutyValueRupees().orElseThrow());
        MoneyAssert.assertMoney(4000000, bucket.amounts().costRupees());
        MoneyAssert.assertBreakdown(Map.of("STAMP_DUTY", 280000.0, "REGISTRATION", 40000.0, "BROKERAGE", 40000.0),
                bucket.amounts().acquisition().rupeesByCode());
        MoneyAssert.assertBreakdown(Map.of("BROKERAGE", 100000.0, "LEGAL_FEE", 20000.0),
                bucket.amounts().transfer().rupeesByCode());
    }

    @Test
    void sales_whenTheHolderWasLeftOut_namesTheLoginsOwn() {
        // Given
        post(SALE).expectStatus().isEqualTo(200);

        // When / Then
        client.get().uri("/api/v1/me/portfolio/properties/sales").header("Authorization", "Bearer " + generateToken(EMAIL)).exchange()
                .expectStatus().isEqualTo(200).expectBody().jsonPath("$.content[0].accountHolderId").isEqualTo(ownHolderId(EMAIL));
    }

    @Test
    void recordSale_whenWellFormed_writesNothingForABrokerTrade() {
        // When
        post(SALE).expectStatus().isEqualTo(200);

        // Then
        assertEquals(0, transactionRepository.findByEmail(EMAIL).size());
        assertEquals(0, portfolioRepository.findByEmail(EMAIL).size());
        assertEquals(0, profitAndLossRepository.findAllByEmail(EMAIL).size());
        assertEquals(0, userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL).size());
    }

    @Test
    void recordSale_whenPostedTwice_expected400AndOneRow() {
        // Given
        post(SALE).expectStatus().isEqualTo(200);

        // When / Then
        post(SALE).expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("is already recorded"));
        assertEquals(1, rows().size());
    }

    @Test
    void recordSale_whenExpensesAreOmitted_expected200WithEmptyBreakdowns() {
        // When
        post("""
                {"propertyName": "Plot 8", "acquiredOn": "2015-06-01", "costRupees": 4000000,
                 "transferredOn": "2025-09-01", "considerationRupees": 10000000, "stampDutyValueRupees": 10500000}""")
                .expectStatus().isEqualTo(200);

        // Then
        assertTrue(rows().getFirst().getBuyChargeBreakup().isEmpty());
        assertTrue(rows().getFirst().getSellChargeBreakup().isEmpty());
    }

    @Test
    void recordSale_whenAnExpenseCodeIsUnknown_expected400AndNothingWritten() {
        // When / Then
        post(SALE.replace("LEGAL_FEE", "PAINTING")).expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("The expense PAINTING is not one of"));
        assertEquals(0, rows().size());
    }

    @Test
    void recordSale_whenSoldBeforeItWasBought_expected400AndNothingWritten() {
        // When / Then
        post(SALE.replace("2025-09-01", "2010-09-01")).expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("A property is sold after it is bought"));
        assertEquals(0, rows().size());
    }

    @Test
    void recordSale_whenThePropertyIsNotNamed_expected400NamingTheFieldAndNothingWritten() {
        // When / Then -- W-386i: refused at the boundary, before the service
        post(SALE.replace("\"propertyName\": \"Plot 7\",", "")).expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Field 'propertyName' must not be blank"));
        assertEquals(0, rows().size());
    }

    @Test
    void recordSale_whenImprovementsAreEntered_expectedStoredReadBackAndListed() throws IOException,
            InterruptedException {
        // Given — W-088g7: the improvements go through the JSON column and back
        String withImprovements = SALE.replace("\"stampDutyValueRupees\": 10500000,", "\"stampDutyValueRupees\": 10500000,"
                + " \"improvements\": [{\"improvedOn\": \"2018-09-15\", \"costRupees\": 1000000}],");

        // When
        post(withImprovements).expectStatus().isEqualTo(200);

        // Then — the stored row, the bucket the tax side reads and the list all carry it as entered
        assertEquals(LocalDate.of(2018, 9, 15), rows().getFirst().getImprovements().getFirst().improvedOn());
        CapitalGainsBucket bucket = capitalGainsSummaryService.summaryFor(EMAIL, "2025-2026", ownTrades(EMAIL)).buckets().getFirst();
        assertEquals(1, bucket.improvements().size());
        MoneyAssert.assertMoney(1000000, bucket.improvements().getFirst().costRupees());
        JsonNode listedImprovement = listed(EMAIL).get(0).get("improvements").get(0);
        assertEquals("2018-09-15", listedImprovement.get("improvedOn").asString());
        MoneyAssert.assertMoney(1000000, listedImprovement.get("costRupees").asDouble());
    }

    @Test
    void recordSale_whenAValuationIsEntered_expectedStoredReadBackAndListed() throws IOException,
            InterruptedException {
        // Given — W-088g8: the valuation goes through its three columns and back
        String withValuation = SALE.replace("\"stampDutyValueRupees\": 10500000,", "\"stampDutyValueRupees\": 10500000,"
                + " \"valuation\": {\"valuedOn\": \"2001-04-01\", \"fairMarketValueRupees\": 2500000,"
                + " \"stampDutyValueRupees\": 2000000},");

        // When
        post(withValuation).expectStatus().isEqualTo(200);

        // Then — the stored row, the bucket the tax side reads and the list all carry it as entered
        assertEquals(LocalDate.of(2001, 4, 1), rows().getFirst().getValuationDate());
        CapitalGainsBucket bucket = capitalGainsSummaryService.summaryFor(EMAIL, "2025-2026", ownTrades(EMAIL)).buckets().getFirst();
        MoneyAssert.assertMoney(2500000, bucket.valuation().orElseThrow().fairMarketValueRupees());
        MoneyAssert.assertMoney(2000000, bucket.valuation().orElseThrow().stampDutyValueRupees());
        JsonNode listed = listed(EMAIL).get(0).get("valuation");
        assertEquals("2001-04-01", listed.get("valuedOn").asString());
        MoneyAssert.assertMoney(2500000, listed.get("fairMarketValueRupees").asDouble());
    }

    @Test
    void recordSale_whenInherited_expectedTheModeAndPreviousOwnerStoredReadBackAndListed() throws IOException,
            InterruptedException {
        // Given — W-226: the previous owner goes through its JSON column and back, beside the mode
        String inherited = """
                {
                  "propertyName": "Plot 11",
                  "acquisitionMode": "INHERITANCE",
                  "acquiredOn": "2019-08-01",
                  "costRupees": 0,
                  "previousOwner": {"acquiredOn": "2003-07-01", "costRupees": 4000000,
                    "acquisitionExpenses": {"STAMP_DUTY": 240000},
                    "improvements": [{"improvedOn": "2010-05-01", "costRupees": 1000000}]},
                  "transferredOn": "2025-10-01",
                  "considerationRupees": 16000000,
                  "stampDutyValueRupees": 16000000
                }""";

        // When
        post(inherited).expectStatus().isEqualTo(200);

        // Then — the stored row, the bucket the tax side reads and the list all carry it as entered
        assertEquals(AcquisitionMode.INHERITANCE, rows().getFirst().getAcquisitionMode());
        CapitalGainsBucket bucket = capitalGainsSummaryService.summaryFor(EMAIL, "2025-2026", ownTrades(EMAIL)).buckets().getFirst();
        assertEquals(LocalDate.of(2003, 7, 1), bucket.previousOwner().orElseThrow().acquiredOn());
        MoneyAssert.assertMoney(240000, bucket.previousOwner().orElseThrow().acquisitionExpenses().get("STAMP_DUTY"));
        JsonNode listed = listed(EMAIL).get(0);
        assertEquals("INHERITANCE", listed.get("acquisitionMode").asString());
        assertEquals("2010-05-01", listed.get("previousOwner").get("improvements").get(0).get("improvedOn").asString());
        MoneyAssert.assertMoney(4000000, listed.get("previousOwner").get("costRupees").asDouble());
    }

    @Test
    void recordSale_whenReceivedOnALiquidation_expectedTheModeAndTheValueOnDistributionStoredReadBackAndListed()
            throws IOException, InterruptedException {
        // Given — W-453c: the company as previous owner, and its value on the day of distribution as the valuation
        String liquidation = """
                {
                  "propertyName": "Plot 12",
                  "acquisitionMode": "LIQUIDATION",
                  "acquiredOn": "2019-08-01",
                  "costRupees": 0,
                  "previousOwner": {"acquiredOn": "2003-07-01", "costRupees": 2000000, "acquisitionExpenses": {},
                    "improvements": []},
                  "valuation": {"valuedOn": "2019-08-01", "fairMarketValueRupees": 6000000},
                  "transferredOn": "2025-10-01",
                  "considerationRupees": 10000000,
                  "stampDutyValueRupees": 10000000
                }""";

        // When
        post(liquidation).expectStatus().isEqualTo(200);

        // Then
        assertEquals(AcquisitionMode.LIQUIDATION, rows().getFirst().getAcquisitionMode());
        CapitalGainsBucket bucket = capitalGainsSummaryService.summaryFor(EMAIL, "2025-2026", ownTrades(EMAIL)).buckets().getFirst();
        assertEquals(LocalDate.of(2019, 8, 1), bucket.valuation().orElseThrow().valuedOn());
        assertEquals("LIQUIDATION", listed(EMAIL).get(0).get("acquisitionMode").asString());
    }

    @Test
    void recordSale_whenThePreviousOwnersCostIsUnknown_expectedTheValueStoredReadBackAndListed()
            throws IOException, InterruptedException {
        // Given — W-453a: the cost left out, the value on the previous owner's date given in its place
        String unknownCost = """
                {
                  "propertyName": "Plot 12",
                  "acquisitionMode": "INHERITANCE",
                  "acquiredOn": "2019-08-01",
                  "costRupees": 0,
                  "previousOwner": {"acquiredOn": "2003-07-01", "fairMarketValueRupees": 3500000,
                    "acquisitionExpenses": {}, "improvements": []},
                  "transferredOn": "2025-10-01",
                  "considerationRupees": 16000000,
                  "stampDutyValueRupees": 16000000
                }""";

        // When
        post(unknownCost).expectStatus().isEqualTo(200);

        // Then — no cost stored, the value carried to the bucket the tax side reads and to the list
        CapitalGainsBucket bucket = capitalGainsSummaryService.summaryFor(EMAIL, "2025-2026", ownTrades(EMAIL)).buckets().getFirst();
        assertThat(bucket.previousOwner().orElseThrow().costRupees()).isNull();
        MoneyAssert.assertMoney(3500000, bucket.previousOwner().orElseThrow().fairMarketValueRupees());
        JsonNode listed = listed(EMAIL).get(0).get("previousOwner");
        assertTrue(listed.get("costRupees") == null || listed.get("costRupees").isNull());
        MoneyAssert.assertMoney(3500000, listed.get("fairMarketValueRupees").asDouble());
    }

    @Test
    void recordSale_whenAnAmountWasTaxedOnReceipt_expectedStoredReadBackAndListed()
            throws IOException, InterruptedException {
        // Given — W-453b: bought below its stamp-duty value, the 20,00,000 above the price taxed that year
        String taxedOnReceipt = """
                {
                  "propertyName": "Plot 7",
                  "acquiredOn": "2018-06-01",
                  "costRupees": 5000000,
                  "taxedOnReceiptRupees": 2000000,
                  "transferredOn": "2025-10-01",
                  "considerationRupees": 10000000,
                  "stampDutyValueRupees": 10000000
                }""";

        // When
        post(taxedOnReceipt).expectStatus().isEqualTo(200);

        // Then — stored, carried to the bucket the tax side reads and to the list
        assertEquals(1, rows().size());
        MoneyAssert.assertMoney(2000000, rows().getFirst().getTaxedOnReceipt());
        CapitalGainsBucket bucket = capitalGainsSummaryService.summaryFor(EMAIL, "2025-2026", ownTrades(EMAIL)).buckets().getFirst();
        MoneyAssert.assertMoney(2000000, bucket.taxedOnReceiptRupees().orElseThrow());
        MoneyAssert.assertMoney(2000000, listed(EMAIL).get(0).get("taxedOnReceiptRupees").asDouble());
    }

    @Test
    void recordSale_whenInheritedWithNoPreviousOwner_expected400AndNothingWritten() {
        // Given / When / Then
        post(SALE.replace("\"costRupees\": 4000000", "\"acquisitionMode\": \"GIFT\", \"costRupees\": 0")
                .replace("\"STAMP_DUTY\": 280000, \"REGISTRATION\": 40000, \"BROKERAGE\": 40000", ""))
                .expectStatus().isEqualTo(400);
        assertEquals(List.of(), rows());
    }

    @Test
    void recordSale_whenAnAgreementIsEntered_expectedStoredReadBackAndListed() throws IOException,
            InterruptedException {
        // Given — W-088g6b: the agreement goes through its JSON column and back, its payment's mode by name
        String withAgreement = SALE.replace("\"stampDutyValueRupees\": 10500000,", "\"stampDutyValueRupees\": 10500000,"
                + " \"agreement\": {\"agreedOn\": \"2025-05-10\", \"stampDutyValueRupees\": 9500000,"
                + " \"payments\": [{\"paidOn\": \"2025-05-10\", \"rupees\": 500000, \"mode\": \"UPI\"}]},");

        // When
        post(withAgreement).expectStatus().isEqualTo(200);

        // Then — the stored row, the bucket the tax side reads and the list all carry it as entered
        assertEquals(LocalDate.of(2025, 5, 10), rows().getFirst().getAgreement().agreedOn());
        CapitalGainsBucket bucket = capitalGainsSummaryService.summaryFor(EMAIL, "2025-2026", ownTrades(EMAIL)).buckets().getFirst();
        MoneyAssert.assertMoney(9500000, bucket.agreement().orElseThrow().stampDutyValueRupees());
        assertEquals(PaymentMode.UPI, bucket.agreement().orElseThrow().payments().getFirst().mode());
        JsonNode listed = listed(EMAIL).get(0).get("agreement");
        assertEquals("2025-05-10", listed.get("agreedOn").asString());
        assertEquals("UPI", listed.get("payments").get(0).get("mode").asString());
        MoneyAssert.assertMoney(500000, listed.get("payments").get(0).get("rupees").asDouble());
    }

    @Test
    void recordSale_whenAnAgreementFollowsTheSale_expected400AndNothingWritten() {
        // Given / When — agreed the day after the sale
        post(SALE.replace("\"stampDutyValueRupees\": 10500000,", "\"stampDutyValueRupees\": 10500000,"
                + " \"agreement\": {\"agreedOn\": \"2025-09-02\", \"stampDutyValueRupees\": 9500000,"
                + " \"payments\": []},"))
                .expectStatus().isEqualTo(400);

        // Then
        assertEquals(0, rows().size());
    }

    @Test
    void recordSale_whenTheStampDutyValueIsMissing_expected400NamingTheFieldAndNothingWritten() {
        // When / Then -- W-088g6 C4a: required on every new sale
        post(SALE.replace("\"stampDutyValueRupees\": 10500000,", "")).expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("stampDutyValueRupees"));
        assertEquals(0, rows().size());
    }

    @Test
    void performanceMetrics_whenOnlyAPropertySaleIsStored_expected200AndNoTrade() {
        // Given
        post(SALE).expectStatus().isEqualTo(200);

        // When — a property sale is not a market trade (W-227, D-1201)
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(EMAIL));
        ResponseEntity<String> response = exchangeSuccessfully(URI.create(serverUrl
                + "/api/v1/me/portfolio/analytics/performance-metrics"), HttpMethod.GET, new HttpEntity<>(headers),
                String.class);
        assertEquals(HttpStatus.OK, response.getStatusCode());

        // Then
        assertEquals(0, JsonMapper.builder().build().readTree(response.getBody()).get("totalTrades").asInt(), response.getBody());
    }

    @Test
    void clearAll_whenAPropertySaleIsStored_clearsIt() throws IOException, InterruptedException {
        // Given
        post(SALE).expectStatus().isEqualTo(200);

        // When
        HttpResponse<Void> cleared = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(serverUrl + "/api/v1/me/portfolio"))
                .header("Authorization", "Bearer " + generateToken(EMAIL)).DELETE().build(), HttpResponse.BodyHandlers.discarding());
        assertEquals(200, cleared.statusCode());

        // Then
        assertEquals(0, rows().size());
    }

    private static final String OTHER = "otherowner@example.com";

    private HttpResponse<String> send(String email, String method, String path)
            throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(serverUrl + "/api/v1/me/portfolio" + path))
                .header("Authorization", "Bearer " + generateToken(email))
                .method(method, HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode listed(String email) throws IOException, InterruptedException {
        HttpResponse<String> response = send(email, "GET", "/properties/sales");
        assertEquals(200, response.statusCode(), response.body());
        return JsonMapper.builder().build().readTree(response.body()).get("content");
    }

    @Test
    void sales_whenTwoAreRecorded_expectedTheLatestSaleFirstAsEntered() throws IOException, InterruptedException {
        // Given — Plot 8 sold in 2024, Plot 7 in 2025
        post(SALE.replace("Plot 7", "Plot 8").replace("2025-09-01", "2024-01-10")).expectStatus().isEqualTo(200);
        post(SALE).expectStatus().isEqualTo(200);

        // When
        JsonNode content = listed(EMAIL);

        // Then
        assertEquals(2, content.size());
        assertEquals("Plot 7", content.get(0).get("propertyName").asString());
        assertEquals("2025-09-01", content.get(0).get("transferredOn").asString());
        assertEquals("2015-06-01", content.get(0).get("acquiredOn").asString());
        MoneyAssert.assertMoney(4000000, content.get(0).get("costRupees").asDouble());
        MoneyAssert.assertMoney(10000000, content.get(0).get("considerationRupees").asDouble());
        MoneyAssert.assertMoney(10500000, content.get(0).get("stampDutyValueRupees").asDouble());
        MoneyAssert.assertMoney(280000, content.get(0).get("acquisitionExpenses").get("STAMP_DUTY").asDouble());
        MoneyAssert.assertMoney(20000, content.get(0).get("transferExpenses").get("LEGAL_FEE").asDouble());
        assertEquals(rows().stream().filter(row -> row.getStockCode().equals("Plot 7")).findFirst().orElseThrow().getId(),
                content.get(0).get("id").asString());
        assertEquals("Plot 8", content.get(1).get("propertyName").asString());
    }

    /** The page holds one sale, so a search of the loaded page alone would miss the rest (W-729). */
    @Test
    void sales_whenSearched_expectedEveryMatchCountedWhateverThePage() throws IOException, InterruptedException {
        // Given — bought on 2015-06-01, sold in 2025, 2024 and 2023; another user's of the same name
        post(SALE).expectStatus().isEqualTo(200);
        post(SALE.replace("Plot 7", "Farm House").replace("2025-09-01", "2024-01-10")).expectStatus().isEqualTo(200);
        post(SALE.replace("Plot 7", "Plot 8").replace("2025-09-01", "2023-05-20")).expectStatus().isEqualTo(200);
        post(OTHER, SALE.replace("Plot 7", "Plot 9")).expectStatus().isEqualTo(200);

        // When / Then
        assertFound("search=plot", 2, "Plot 7");
        assertFound("search=PLOT%202023-05", 1, "Plot 8");
        assertFound("search=2024-01-10", 1, "Farm House");
        assertFound("search=2015-06", 3, "Plot 7");
        assertFound("search=purchase%20farm", 1, "Farm House");
        assertFound("acquisitionMode=PURCHASE&search=", 3, "Plot 7");
        assertEquals(0, found("acquisitionMode=GIFT").get("page").get("totalElements").asInt());
        assertEquals(0, found("search=villa").get("page").get("totalElements").asInt());
        assertEquals(400, send(EMAIL, "GET", "/properties/sales?acquisitionMode=FOUND").statusCode());
    }

    private void assertFound(String query, int total, String latest) throws IOException, InterruptedException {
        JsonNode page = found(query);
        assertEquals(total, page.get("page").get("totalElements").asInt(), query);
        assertEquals(latest, page.get("content").get(0).get("propertyName").asString(), query);
    }

    private JsonNode found(String query) throws IOException, InterruptedException {
        HttpResponse<String> response = send(EMAIL, "GET", "/properties/sales?size=1&" + query);
        assertEquals(200, response.statusCode(), response.body());
        return JsonMapper.builder().build().readTree(response.body());
    }

    /** The totals are the search's, not the page's (W-837). */
    @Test
    void totals_whenSearched_expectedEveryMatchAddedAndNobodyElses() throws IOException, InterruptedException {
        // Given — Plot 7 for ₹1,00,00,000, Plot 8 for ₹90,00,000, a farm for ₹80,00,000, and another user's Plot 9
        post(SALE).expectStatus().isEqualTo(200);
        post(SALE.replace("Plot 7", "Plot 8").replace("10000000", "9000000")).expectStatus().isEqualTo(200);
        post(SALE.replace("Plot 7", "Farm House").replace("10000000", "8000000")).expectStatus().isEqualTo(200);
        post(OTHER, SALE.replace("Plot 7", "Plot 9")).expectStatus().isEqualTo(200);

        // When / Then — each cost ₹40,00,000 with ₹3,60,000 of expenses, and ₹1,20,000 of expenses on its sale
        assertTotals("?search=plot", 2, 8_000_000, 720_000, 19_000_000, 240_000);
        assertTotals("", 3, 12_000_000, 1_080_000, 27_000_000, 360_000);
        assertTotals("?acquisitionMode=GIFT", 0, 0, 0, 0, 0);
    }

    private void assertTotals(String query, int sales, double cost, double acquisitionExpenses, double consideration, double transferExpenses)
            throws IOException, InterruptedException {
        HttpResponse<String> response = send(EMAIL, "GET", "/properties/sales/totals" + query);
        assertEquals(200, response.statusCode(), response.body());
        JsonNode totals = JsonMapper.builder().build().readTree(response.body());
        assertEquals(sales, totals.get("sales").asInt());
        MoneyAssert.assertMoney(cost, totals.get("costRupees").asDouble());
        MoneyAssert.assertMoney(acquisitionExpenses, totals.get("acquisitionExpensesRupees").asDouble());
        MoneyAssert.assertMoney(consideration, totals.get("considerationRupees").asDouble());
        MoneyAssert.assertMoney(transferExpenses, totals.get("transferExpensesRupees").asDouble());
    }

    /** A front end says a refusal in its own words from the code (W-841). */
    @Test
    void recordSale_whenRefused_expectedTheReasonBesideTheSentence() {
        // Given
        post(SALE).expectStatus().isEqualTo(200);

        // When / Then
        post(SALE).expectStatus().isEqualTo(400).expectBody().jsonPath("$.refusal.reason").isEqualTo("ALREADY_RECORDED")
                .jsonPath("$.detail").isEqualTo("The sale of Plot 7 bought on 2015-06-01 and sold on 2025-09-01 is already recorded");
    }

    @Test
    void sales_whenAnotherUserHasOne_expectedOnlyYourOwn() throws IOException, InterruptedException {
        // Given
        post(OTHER, SALE.replace("Plot 7", "Plot 9")).expectStatus().isEqualTo(200);
        post(SALE).expectStatus().isEqualTo(200);

        // When
        JsonNode content = listed(EMAIL);

        // Then
        assertEquals(1, content.size());
        assertEquals("Plot 7", content.get(0).get("propertyName").asString());
    }

    @Test
    void removeSale_whenYours_expected200TheRowGoneAndTheSameSaleEnteredAgain()
            throws IOException, InterruptedException {
        // Given
        post(SALE).expectStatus().isEqualTo(200);
        String id = rows().getFirst().getId();

        // When
        HttpResponse<String> removed = send(EMAIL, "DELETE", "/properties/sales/" + id);

        // Then — gone, and no longer a duplicate
        assertEquals(200, removed.statusCode(), removed.body());
        assertEquals("Property sale removed: Plot 7", removed.body());
        assertEquals(0, rows().size());
        post(SALE.replace("10000000", "9500000")).expectStatus().isEqualTo(200);
        MoneyAssert.assertMoney(9500000, rows().getFirst().getSellPrice());
    }

    @Test
    void removeSale_whenAnotherUsers_expected400AndTheRowKept() throws IOException, InterruptedException {
        // Given
        post(SALE).expectStatus().isEqualTo(200);
        String id = rows().getFirst().getId();

        // When
        HttpResponse<String> refused = send(OTHER, "DELETE", "/properties/sales/" + id);

        // Then
        assertEquals(400, refused.statusCode(), refused.body());
        assertTrue(refused.body().contains("No property sale " + id + " of yours"), refused.body());
        assertEquals("NOT_ON_FILE", JsonMapper.builder().build().readTree(refused.body()).get("refusal").get("reason").asString());
        assertEquals(1, rows().size());
    }

    @Test
    void record_whenAskedForTheSale_answersItAsListedAndTheSameWhenRemoved() throws IOException, InterruptedException {
        // When
        HttpResponse<String> recorded = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(serverUrl + "/api/v1/me/portfolio/property-sales"))
                .header("Authorization", "Bearer " + generateToken(EMAIL)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(SALE)).build(), HttpResponse.BodyHandlers.ofString());

        // Then
        assertEquals(201, recorded.statusCode(), recorded.body());
        JsonNode sale = JsonMapper.builder().build().readTree(recorded.body());
        assertThat(sale.get("propertyName").asString()).isEqualTo("Plot 7");
        assertThat(sale.get("transferredOn").asString()).isEqualTo("2025-09-01");
        assertThat(sale).isEqualTo(listed(EMAIL).get(0));

        // When — another user asks first
        String path = "/property-sales/" + sale.get("id").asString();
        HttpResponse<String> refused = send(OTHER, "DELETE", path);
        HttpResponse<String> removed = send(EMAIL, "DELETE", path);

        // Then
        assertEquals(400, refused.statusCode(), refused.body());
        assertEquals(200, removed.statusCode(), removed.body());
        assertThat(JsonMapper.builder().build().readTree(removed.body())).isEqualTo(sale);
        assertEquals(0, rows().size());
    }
}
