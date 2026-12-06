package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.entity.model.RealisedProfits;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

/**
 * Profit and loss per account holder (W-505a, D-1276): a sale folds into its holder's row, the route answers one holder's, the
 * OUTSOURCED trades on the own holder move to their person, and the rebuild replaces a row written before by one per holder.
 *
 * <p>No rate card is stored (the cleanup truncates them), so every trade is priced with no charge: a lot of 10 bought at ₹100 and
 * sold at ₹150 has purchase ₹1,000, sale ₹1,500 and profit ₹500; Ravi's 4 bought at ₹100 and sold at ₹120 have ₹400, ₹480, ₹80.
 * All in the year 2025-2026.
 */
class ProfitAndLossByHolderIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "pnl-holders@example.com";
    private static final String YEAR = "2025-2026";
    private static final String TRADE = "/api/v1/me/portfolio/transaction/v2";
    private static final Set<LocalDate> RAVIS_DATES = Set.of(LocalDate.of(2026, 1, 6), LocalDate.of(2026, 1, 7), LocalDate.of(2026, 1, 21));
    private static final String PNL = "/api/v1/me/portfolio/profit-and-loss?financialYear=" + YEAR;

    @Autowired
    private UserChargeRepository userChargeRepository;

    private ResponseEntity<String> call(String email, String role, HttpMethod method, String path, Object body) {
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email, role));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private static JsonNode json(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JsonMapper.builder().build().readTree(response.getBody());
    }

    private void trade(String side, String holderId, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("accountHolderId", holderId);
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(OWNER, "USER", HttpMethod.POST, TRADE, body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    /** The own holder's 10 and, on {@code ravisHolder}, Ravi's 4, each bought and sold. */
    private void tradeBoth(String ravisHolder) {
        trade("BUY", ownHolderId(OWNER), 10, 100, "2026-01-05");
        trade("SELL", ownHolderId(OWNER), 10, 150, "2026-01-20");
        trade("BUY", ravisHolder, 4, 100, "2026-01-06");
        trade("SELL", ravisHolder, 4, 120, "2026-01-21");
    }

    /**
     * Ravi's rows entered as OUTSOURCED before W-505b: the column the move reads, which no request sets since, written as a release
     * leaves it (W-505b C4a).
     */
    private void markRavisRowsOutsourced() {
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        for (String table : List.of("assets", "transactions")) {
            jdbc.update("UPDATE portfolio." + table + " SET account_type = 'OUTSOURCED' WHERE email = ? AND transaction_date IN (?, ?, ?)",
                    OWNER, LocalDate.of(2026, 1, 6), LocalDate.of(2026, 1, 7), LocalDate.of(2026, 1, 21));
        }
        jdbc.update("UPDATE portfolio.trade_outcomes SET account_type = 'OUTSOURCED' WHERE email = ? AND sell_date = ?", OWNER,
                LocalDate.of(2026, 1, 21));
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
    }

    private static RealisedProfits gains(double purchase, double sale, double profit) {
        FinancialReport report = FinancialReport.empty();
        report.setPurchaseAmount(purchase);
        report.setSellAmount(sale);
        report.setProfit(profit);
        RealisedProfits profits = RealisedProfits.empty();
        profits.setGainsByAssetAndSegment(new EnumMap<>(Map.of(AssetType.EQUITY, new EnumMap<>(Map.of(TradeSegment.DELIVERY, report)))));
        return profits;
    }

    /** The row a login had before W-505a: no holder, the SELF figures and the OUTSOURCED ones in two buckets. */
    private void storeLegacyRow(double ownSale) {
        profitAndLossRepository.deleteAll(profitAndLossRepository.findAllByEmail(OWNER));
        ProfitAndLossEntity legacy = new ProfitAndLossEntity(OWNER, null, YEAR);
        legacy.setRealisedProfits(gains(1000, ownSale, ownSale - 1000));
        legacy.setOutSourcedRealisedProfits(gains(400, 480, 80));
        profitAndLossRepository.save(legacy);
    }

    private String rebuild(boolean dryRun) {
        return "/api/v1/admin/portfolio/users/" + OWNER + "/profit-and-loss/by-holder?dryRun=" + dryRun;
    }

    @Test
    void getProfitAndLoss_whenTwoHoldersSell_answersEachHoldersOwnFigures() {
        // Given
        String ravi = holderId(OWNER, "Ravi");
        tradeBoth(ravi);

        // When
        JsonNode own = json(call(OWNER, "USER", HttpMethod.GET, PNL, null));
        JsonNode ravis = json(call(OWNER, "USER", HttpMethod.GET, PNL + "&accountHolderId=" + ravi, null));

        // Then
        assertThat(own.get("accountHolder").asString()).isEqualTo("Self");
        assertMoney(1500.0, delivery(own).get("sellAmount").asDouble());
        assertMoney(500.0, delivery(own).get("profit").asDouble());
        assertThat(ravis.get("accountHolderId").asString()).isEqualTo(ravi);
        assertMoney(480.0, delivery(ravis).get("sellAmount").asDouble());
        assertMoney(80.0, delivery(ravis).get("profit").asDouble());
        assertThat(own.has("outSourcedRealisedProfits")).isFalse();
    }

    @Test
    void moveFromOwn_whenOutsourcedTradesSitOnTheOwnHolder_movesThemWithTheirChargesAndNothingElse() {
        // Given — Ravi's OUTSOURCED trades on the own holder, as V35 left a trade naming no holder
        String ravi = holderId(OWNER, "Ravi");
        String own = ownHolderId(OWNER);
        tradeBoth(own);
        trade("BUY", own, 2, 100, "2026-01-07");
        markRavisRowsOutsourced();

        // When
        JsonNode moved = json(call(OWNER, "USER", HttpMethod.POST, "/api/v1/me/portfolio/account-holders/" + ravi + "/outsourced-from-own",
                null));
        JsonNode again = json(call(OWNER, "USER", HttpMethod.POST, "/api/v1/me/portfolio/account-holders/" + ravi + "/outsourced-from-own",
                null));

        // Then — the open lot (a lot sold whole is gone), Ravi's three trades, one outcome row; the SELF ones stay
        assertThat(moved.get("lots").asInt()).isEqualTo(1);
        assertThat(moved.get("transactions").asInt()).isEqualTo(3);
        assertThat(moved.get("tradeOutcomes").asInt()).isEqualTo(1);
        assertThat(again.get("lots").asInt() + again.get("transactions").asInt() + again.get("tradeOutcomes").asInt()).isZero();
        List<AssetEntity> lots = portfolioRepository.findByEmail(OWNER);
        assertThat(lots).allSatisfy(lot -> assertThat(lot.getAccountHolderId())
                .isEqualTo(RAVIS_DATES.contains(lot.getTransactionDate()) ? ravi : own));
        assertThat(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(OWNER)).hasSize(5)
                .allSatisfy(charge -> assertThat(charge.getAccountHolderId())
                        .isEqualTo(RAVIS_DATES.contains(charge.getTransactionDate()) ? ravi : own));
    }

    @Test
    void moveFromOwn_whenTheHolderNamedIsTheOwn_answers400() {
        // When
        ResponseEntity<String> refused = call(OWNER, "USER", HttpMethod.POST,
                "/api/v1/me/portfolio/account-holders/" + ownHolderId(OWNER) + "/outsourced-from-own", null);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("already on the account's own holder");
    }

    @Test
    void rebuild_whenARowFromBeforeHoldsBothBuckets_replacesItByOneRowPerHolder() {
        // Given — the trades as stored facts, and the row they had made before W-505a
        String ravi = holderId(OWNER, "Ravi");
        tradeBoth(ravi);
        storeLegacyRow(1500);

        // When
        JsonNode dry = json(call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(true), null));
        JsonNode run = json(call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(false), null));
        JsonNode second = json(call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(false), null));

        // Then
        assertThat(dry.get("written").asBoolean()).isFalse();
        assertThat(dry.get("legacyRows").asInt()).isEqualTo(1);
        assertThat(dry.get("differences").size()).isZero();
        assertThat(run.get("written").asBoolean()).isTrue();
        assertThat(run.get("rebuiltRows").asInt()).isEqualTo(2);
        assertThat(second.get("written").asBoolean()).isFalse();
        assertThat(profitAndLossRepository.findAllByEmail(OWNER)).hasSize(2)
                .allSatisfy(row -> assertThat(row.getAccountHolderId()).isNotNull());
        assertMoney(1500.0, delivery(json(call(OWNER, "USER", HttpMethod.GET, PNL, null))).get("sellAmount").asDouble());
        assertMoney(480.0, delivery(json(call(OWNER, "USER", HttpMethod.GET, PNL + "&accountHolderId=" + ravi, null)))
                .get("sellAmount").asDouble());
    }

    @Test
    void rebuild_whenTheStoredRowIsOffByAPaisa_answers400AndChangesNothing() {
        // Given — ₹1,500.01 stored where the facts give ₹1,500.00
        tradeBoth(holderId(OWNER, "Ravi"));
        storeLegacyRow(1500.01);

        // When
        ResponseEntity<String> refused = call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(false), null);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("2025-2026 sale: stored ₹1980.01, rebuilt ₹1980.00");
        assertThat(profitAndLossRepository.findAllByEmail(OWNER)).hasSize(1)
                .allSatisfy(row -> assertThat(row.getAccountHolderId()).isNull());
    }

    @Test
    void rebuild_whenSalesCarryFractionsOfAPaisa_rebuildsTheirExactSum() {
        // Given — the own holder's share bought at ₹100 and sold at ₹100.125, twice, each sale's profit stored as ₹0.125 as older
        // rows carry fractions of a paisa: ₹200.25 sold and ₹0.25 profit together; Ravi's 4 bought at ₹100 and sold at ₹120, so
        // the year is split; rounding the running total to the paisa after each sale would give ₹200.26 and ₹0.26 (W-508)
        String own = ownHolderId(OWNER);
        trade("BUY", own, 2, 100, "2026-01-05");
        trade("SELL", own, 1, 100.125, "2026-01-20");
        trade("SELL", own, 1, 100.125, "2026-01-21");
        String ravi = holderId(OWNER, "Ravi");
        trade("BUY", ravi, 4, 100, "2026-01-06");
        trade("SELL", ravi, 4, 120, "2026-01-22");
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.trade_outcomes SET net_profit = 0.125 WHERE email = ? AND sell_price = ?",
                OWNER, 100.125);
        profitAndLossRepository.deleteAll(profitAndLossRepository.findAllByEmail(OWNER));
        ProfitAndLossEntity legacy = new ProfitAndLossEntity(OWNER, null, YEAR);
        legacy.setRealisedProfits(gains(200, 200.25, 0.25));
        legacy.setOutSourcedRealisedProfits(gains(400, 480, 80));
        profitAndLossRepository.save(legacy);

        // When
        JsonNode dry = json(call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(true), null));
        JsonNode run = json(call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(false), null));

        // Then — the year, its month and its fortnight each hold the exact sum
        assertThat(dry.get("differences").size()).as(dry.toString()).isZero();
        assertThat(run.get("written").asBoolean()).isTrue();
        JsonNode year = delivery(json(call(OWNER, "USER", HttpMethod.GET, PNL, null)));
        assertMoney(200.25, year.get("sellAmount").asDouble());
        assertMoney(0.25, year.get("profit").asDouble());
        assertMoney(0.25, year.get("monthlyReport").get("JANUARY").get("profit").asDouble());
        assertMoney(0.25, year.get("monthlyReport").get("JANUARY").get("secondFortnightReport").get("profit").asDouble());
    }

    @Test
    void rebuild_whenAYearIsOneHoldersAndNothingWasOutsourced_keepsItsStoredRowNamingThatHolder() {
        // Given — the own holder's 10 bought at ₹100 and sold at ₹150 (₹1,500.00 by the facts) and the year's row stored a paisa
        // apart (₹1,500.01, ₹500.01), as the live fold's rounding after every sale leaves rows (W-510)
        String own = ownHolderId(OWNER);
        trade("BUY", own, 10, 100, "2026-01-05");
        trade("SELL", own, 10, 150, "2026-01-20");
        profitAndLossRepository.deleteAll(profitAndLossRepository.findAllByEmail(OWNER));
        ProfitAndLossEntity legacy = new ProfitAndLossEntity(OWNER, null, YEAR);
        legacy.setRealisedProfits(gains(1000, 1500.01, 500.01));
        profitAndLossRepository.save(legacy);

        // When
        JsonNode dry = json(call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(true), null));
        JsonNode run = json(call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(false), null));
        JsonNode second = json(call("operator@example.com", "SUPER_USER", HttpMethod.POST, rebuild(false), null));

        // Then — one row, the own holder's, its figures as stored
        assertThat(dry.get("differences").size()).as(dry.toString()).isZero();
        assertThat(run.get("written").asBoolean()).isTrue();
        assertThat(second.get("written").asBoolean()).isFalse();
        assertThat(profitAndLossRepository.findAllByEmail(OWNER)).hasSize(1)
                .allSatisfy(row -> assertThat(row.getAccountHolderId()).isEqualTo(own));
        JsonNode year = delivery(json(call(OWNER, "USER", HttpMethod.GET, PNL, null)));
        assertMoney(1500.01, year.get("sellAmount").asDouble());
        assertMoney(500.01, year.get("profit").asDouble());
    }
}
