package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.brokercharges.entity.model.YearlyChargeSummary;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.model.DemergerDetail;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Writes one holding from its replay through the admin route (W-540d2a). No rate cards: the hand-worked figures carry no charge. */
class HoldingRebuildIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "holding-rebuild@example.com";
    private static final String YEAR = "2023-2024";
    private static final String REBUILD = "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CorporateActionService corporateActionService;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY", "TCS", "PARENTCO", "MAINCO", "CHILDCO");
    }

    @Test
    void rebuild_whenLateSplitChangesTheReplay_writesItAndThenDoesNothing() {
        // Given: the approved late split, stored before its action was performed; a charge summary the rebuild must keep
        lateSplitStored();
        JsonNode chargesBefore = keepChargeSummary();
        JsonNode holdingChargesBefore = holdingCharges();
        assertMoney(-2880.0, delivery(profitAndLoss()).get("profit").asDouble());

        // When
        ResponseEntity<String> answered = rebuild();

        // Then: 6 × 520 − 6 × 1,000 = −2,880 becomes 6 × 520 − 6 × 500 = +120; 8 held becomes 14 at ₹500
        JsonNode result = ok(answered);
        assertThat(result.get("status").asString()).isEqualTo("REBUILT");
        assertMoney(-2880.0, result.get("before").get("realisedGainByYear").get(YEAR).asDouble());
        assertMoney(120.0, result.get("after").get("realisedGainByYear").get(YEAR).asDouble());
        assertThat(result.get("before").get("lots").get(0).get("quantity").asDouble()).isEqualTo(8.0);
        assertThat(result.get("after").get("lots").get(0).get("quantity").asDouble()).isEqualTo(14.0);
        assertMoney(500.0, result.get("after").get("lots").get(0).get("price").asDouble());
        assertMoney(120.0, delivery(profitAndLoss()).get("profit").asDouble());
        assertThat(profitAndLoss().get("realisedProfits").get("yearlyChargeSummary")).isEqualTo(chargesBefore);
        assertThat(holdingCharges()).isEqualTo(holdingChargesBefore);
        assertThat(holdingCharges().get("buy").get("sourceCount").asInt()).isEqualTo(1);
        assertThat(holdingCharges().get("sell").get("sourceCount").asInt()).isEqualTo(1);
        assertThat(ok(call(HttpMethod.GET, REBUILD + "/differences", "SUPER_USER", null)).get("content")).isEmpty();
        assertThat(corrections().size()).as(corrections()::toString).isEqualTo(1);
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("UNCHANGED");
        assertThat(corrections().size()).as("an unchanged rebuild writes no correction").isEqualTo(1);
    }

    @Test
    void rebuild_whenHolderHasOtherSales_recomputesTheYearAndLeavesPropertyAlone() {
        // Given: INFY +40 altered to +41, TCS +100, and a property row; key-only patching would leave 139, not 140
        trade("INFY", "BUY", 10, 100, "2024-01-01");
        trade("INFY", "SELL", 4, 110, "2024-02-01");
        trade("TCS", "BUY", 5, 200, "2024-01-02");
        trade("TCS", "SELL", 2, 250, "2024-03-01");
        TradeOutcomeEntity altered = rowOf("INFY");
        altered.setNetProfit(altered.getNetProfit() + 1);
        tradeOutcomeRepository.save(altered);
        recordPropertySale();
        TradeOutcomeEntity property = propertyRow();

        // When
        JsonNode result = ok(rebuild("INFY"));

        // Then
        assertMoney(41.0, result.get("before").get("realisedGainByYear").get(YEAR).asDouble());
        assertMoney(40.0, result.get("after").get("realisedGainByYear").get(YEAR).asDouble());
        assertMoney(140.0, delivery(profitAndLoss()).get("profit").asDouble());
        TradeOutcomeEntity propertyAfter = propertyRow();
        assertThat(propertyAfter.getId()).isEqualTo(property.getId());
        assertThat(propertyAfter.getNetProfit()).isEqualTo(property.getNetProfit());
        assertNoDifferences();
    }

    @Test
    void rebuild_whenKeyHasFlowlessTrade_refusesAndKeepsStoredRows() {
        // Given
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 6, 520, "2024-03-01");
        TransactionEntity buy = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow();
        buy.setTradeFlow(null);
        transactionRepository.save(buy);
        TradeOutcomeEntity stored = rowOf("INFY");
        stored.setNetProfit(stored.getNetProfit() + 1);
        tradeOutcomeRepository.save(stored);

        // When
        JsonNode result = ok(rebuild());

        // Then
        assertThat(result.get("status").asString()).isEqualTo("REFUSED_V1_FLOW");
        assertThat(result.get("differences")).isNotEmpty();
        assertThat(result.get("after")).isEqualTo(result.get("before"));
        assertThat(rowOf("INFY").getId()).isEqualTo(stored.getId());
        assertThat(rowOf("INFY").getNetProfit()).isEqualTo(stored.getNetProfit());
    }

    @Test
    void rebuild_whenReplayCannotRun_refusesAndKeepsTheLot() {
        // Given: an action reached the lot, but no applied-action ledger row proves it
        trade("BUY", 10, 1000, "2024-01-01");
        AssetEntity stored = portfolioRepository.findByEmail(EMAIL).getFirst();
        stored.setCorporateActionType(CorporateActionType.BONUS);
        portfolioRepository.save(stored);

        // When
        JsonNode result = ok(rebuild());

        // Then
        assertThat(result.get("status").asString()).isEqualTo("REFUSED_NOT_REPLAYED");
        assertThat(result.get("reason").asString()).contains("ledger");
        assertThat(portfolioRepository.findByEmail(EMAIL).getFirst().getId()).isEqualTo(stored.getId());
        assertThat(portfolioRepository.findByEmail(EMAIL).getFirst().getQuantity()).isEqualTo(10.0);
    }

    @Test
    void rebuild_whenDemergerChildDiffers_writesTheWholeFamily() {
        // Given
        demergerStored();

        // When
        JsonNode result = ok(rebuild("CHILDCO"));

        // Then: the child costs 1,200 × 20/100 × 2/1 = 480; every family member agrees with the replay afterwards
        assertThat(result.get("status").asString()).isEqualTo("REBUILT");
        assertMoney(481.0, lot(result.get("before"), "CHILDCO").get("price").asDouble());
        assertMoney(480.0, lot(result.get("after"), "CHILDCO").get("price").asDouble());
        assertNoDifferences();
        assertThat(corrections().size()).as("one correction per changed key: only CHILDCO differed").isEqualTo(1);
        assertThat(corrections().get(0).get("stockCode").asString()).isEqualTo("CHILDCO");
    }

    @Test
    void rebuild_whenPnlWriteFails_rollsBackLotsOutcomesAndGains() {
        // Given
        lateSplitStored();
        AssetEntity storedLot = portfolioRepository.findByEmail(EMAIL).getFirst();
        TradeOutcomeEntity storedRow = rowOf("INFY");
        refusePnlWrites();

        // When
        ResponseEntity<String> refused;
        try {
            refused = rebuild();
        } finally {
            allowPnlWrites();
        }

        // Then
        assertThat(refused.getStatusCode().value()).as(refused.getBody()).isEqualTo(500);
        assertThat(portfolioRepository.findByEmail(EMAIL)).hasSize(1);
        assertThat(portfolioRepository.findByEmail(EMAIL).getFirst().getId()).isEqualTo(storedLot.getId());
        assertThat(portfolioRepository.findByEmail(EMAIL).getFirst().getQuantity()).isEqualTo(8.0);
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).hasSize(1);
        assertThat(rowOf("INFY").getId()).isEqualTo(storedRow.getId());
        assertMoney(-2880.0, rowOf("INFY").getNetProfit());
        assertMoney(-2880.0, delivery(profitAndLoss()).get("profit").asDouble());
    }

    private void demergerStored() {
        trade("PARENTCO", "BUY", 10, 1000, "2024-01-01");
        trade("PARENTCO", "BUY", 5, 1200, "2024-01-05");
        trade("PARENTCO", "SELL", 4, 1100, "2024-01-10");
        CorporateActionEntity demerger = action("PARENTCO", CorporateActionType.DEMERGER, null);
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio("1:2");
        detail.setDemergerPriceRatio("80:20");
        detail.setMainStockCode("MAINCO");
        detail.setMainStockName("MAINCO");
        DemergerDetail.DemergerStock child = new DemergerDetail.DemergerStock();
        child.setStockCode("CHILDCO");
        child.setStockName("CHILDCO");
        detail.setDemergerStocks(List.of(child));
        demerger.setDemergerDetail(detail);
        corporateActionRepository.save(demerger);
        corporateActionService.performPendingCorporateAction(EMAIL, demerger, BrokerName.ZERODHA);
        trade("CHILDCO", "SELL", 3, 450, "2024-03-01");
        trade("MAINCO", "SELL", 6, 900, "2024-03-01");
        AssetEntity childLot = portfolioRepository.findByEmail(EMAIL).stream()
                .filter(lot -> "CHILDCO".equals(lot.getStockCode())).findFirst().orElseThrow();
        childLot.setPrice(481.0);
        portfolioRepository.save(childLot);
    }

    private CorporateActionEntity action(String stockCode, CorporateActionType type, String ratio) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode(stockCode);
        action.setStockName(stockCode);
        action.setType(type);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(LocalDate.of(2024, 2, 1));
        action.setExDate(LocalDate.of(2024, 2, 1));
        action.setAllotmentDate(LocalDate.of(2024, 2, 3));
        action.setRatio(ratio);
        action.setPriority(1);
        return action;
    }

    private void recordPropertySale() {
        String sale = """
                {"propertyName":"Plot 9","acquiredOn":"2015-06-01","costRupees":400000,
                 "transferredOn":"2024-03-15","considerationRupees":1000000,"stampDutyValueRupees":1000000}""";
        ResponseEntity<String> recorded = call(HttpMethod.POST, "/api/v1/me/portfolio/properties/sales", "USER", sale);
        assertThat(recorded.getStatusCode().value()).as(recorded.getBody()).isEqualTo(200);
    }

    private TradeOutcomeEntity propertyRow() {
        return tradeOutcomeRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getAssetType() == AssetType.LAND_OR_BUILDING).findFirst().orElseThrow();
    }

    private TradeOutcomeEntity rowOf(String stockCode) {
        return tradeOutcomeRepository.findByEmail(EMAIL).stream()
                .filter(row -> stockCode.equals(row.getStockCode())).findFirst().orElseThrow();
    }

    private static JsonNode lot(JsonNode figures, String stockCode) {
        for (JsonNode lot : figures.get("lots")) {
            if (stockCode.equals(lot.get("stockCode").asString())) {
                return lot;
            }
        }
        throw new AssertionError("No " + stockCode + " lot in " + figures);
    }

    private void assertNoDifferences() {
        JsonNode page = ok(call(HttpMethod.GET, REBUILD + "/differences", "SUPER_USER", null));
        assertThat(page.get("content")).as(page::toString).isEmpty();
    }

    private void refusePnlWrites() {
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.execute("""
                CREATE FUNCTION portfolio.reject_holding_rebuild() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'forced holding rebuild failure'; END;
                $$""");
        jdbc.execute("CREATE TRIGGER reject_holding_rebuild BEFORE UPDATE ON portfolio.profit_and_loss "
                + "FOR EACH ROW EXECUTE FUNCTION portfolio.reject_holding_rebuild()");
    }

    private void allowPnlWrites() {
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.execute("DROP TRIGGER IF EXISTS reject_holding_rebuild ON portfolio.profit_and_loss");
        jdbc.execute("DROP FUNCTION IF EXISTS portfolio.reject_holding_rebuild");
    }

    private void lateSplitStored() {
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 6, 520, "2024-03-01");
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("INFY");
        split.setStockName("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2024, 2, 1));
        split.setExDate(LocalDate.of(2024, 2, 1));
        split.setRatio("2:1");
        split.setPriority(1);
        corporateActionRepository.save(split);
        corporateActionService.performPendingCorporateAction(EMAIL, split, BrokerName.ZERODHA);
    }

    private JsonNode keepChargeSummary() {
        ProfitAndLossEntity year = profitAndLossRepository
                .findByEmailAndAccountHolderIdAndFinancialYear(EMAIL, ownHolderId(EMAIL), YEAR).orElseThrow();
        YearlyChargeSummary charges = new YearlyChargeSummary();
        charges.merge(Map.of("BROKERAGE", 7.0), LocalDateTime.of(2024, 3, 1, 12, 0));
        year.getRealisedProfits().setYearlyChargeSummary(charges);
        profitAndLossRepository.save(year);
        return profitAndLoss().get("realisedProfits").get("yearlyChargeSummary");
    }

    private void trade(String side, double quantity, double price, String date) {
        trade("INFY", side, quantity, price, date);
    }

    private void trade(String stockCode, String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(EMAIL));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", "USER", body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    private ResponseEntity<String> rebuild() {
        return rebuild("INFY");
    }

    private ResponseEntity<String> rebuild(String stockCode) {
        Map<String, Object> body = Map.of("stockCode", stockCode, "brokerName", "ZERODHA",
                "accountHolderId", ownHolderId(EMAIL));
        return call(HttpMethod.POST, REBUILD, "SUPER_USER", body);
    }

    private JsonNode corrections() {
        ResponseEntity<String> page = call(HttpMethod.GET, "/api/v1/me/portfolio/holding-corrections", "USER", null);
        assertThat(page.getStatusCode().value()).as(page.getBody()).isEqualTo(200);
        return ok(page).get("content");
    }

    private JsonNode holdingCharges() {
        JsonNode holdings = ok(call(HttpMethod.GET, "/api/v1/me/portfolio/stocks/INFY", "USER", null));
        assertThat(holdings).hasSize(1);
        return holdings.get(0).get("charges");
    }

    private JsonNode profitAndLoss() {
        String path = "/api/v1/me/portfolio/profit-and-loss?financialYear=" + YEAR
                + "&accountHolderId=" + ownHolderId(EMAIL);
        return ok(call(HttpMethod.GET, path, "USER", null));
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
    }

    private static JsonNode ok(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JSON.readTree(response.getBody());
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL, role));
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method,
                new HttpEntity<>(body, headers), String.class);
    }
}
