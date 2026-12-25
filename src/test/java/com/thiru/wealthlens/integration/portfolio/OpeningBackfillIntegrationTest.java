package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeCategory;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeSide;
import com.thiru.wealthlens.portfolio.charges.dto.enums.RoundingPolicy;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeScheduleResolver;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

class OpeningBackfillIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "checkpoint@example.com";
    private static final String HOLDER = "Holder One";
    private static final String OTHER = "Holder Two";
    private static final String OPENING = "2020-04-01";
    private static final String MOVEMENTS = "/api/v1/me/portfolio/movements";
    private static final String[] HEADER = {"Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type", "Auction",
        "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time"};

    @Autowired
    private CorporateActionRepository actions;

    @Autowired
    private CorporateActionService corporate;

    @Autowired
    private ChargeScheduleRepository schedules;

    @Autowired
    private ChargeScheduleResolver chargeResolver;

    @BeforeEach
    void setUpCheckpoint() {
        registerIsins("INFY");
        setStart();
    }

    @Test
    void importTrades_whenStatementHistoryMatches_retiresOpeningAndMovesStartToStatedPeriod() {
        // Given
        statementOpening();

        // When
        importCoveredFile(tradebook(equity("2025-03-01", "buy", 10, 100, "BUY1", "BUY1")),
                "2025-01-01", "2025-12-10")
                .expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Import start moved from 2025-12-11 to 2025-01-01"));

        // Then
        assertRetired(1, 10.0);
        assertThat(importStart()).isEqualTo(LocalDate.of(2025, 1, 1));
    }

    @Test
    void importTrades_whenStatementDayHasABuyAndSale_countsBothBeforeRetiringOpening() {
        // Given
        statementOpening();
        byte[] file = tradebook(equity("2025-03-01", "buy", 10, 100, "BUY1", "BUY1"),
                equity("2025-12-10", "buy", 5, 100, "BUY2", "BUY2"),
                equity("2025-12-10", "sell", 5, 150, "SELL1", "SELL1"));

        // When
        importCoveredFile(file, "2025-01-01", "2025-12-10").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Opening backfill: 3 recorded"));

        // Then
        assertRetired(3, 10.0);
        assertThat(recordedTrades()).isEqualTo(3);
    }

    @Test
    void importTrades_whenStatementCoverageStopsTheDayBefore_keepsTheOpening() {
        // Given
        statementOpening();

        // When
        importCoveredFile(tradebook(equity("2025-03-01", "buy", 10, 100, "BUY1", "BUY1")),
                "2025-01-01", "2025-12-09")
                .expectStatus().isEqualTo(200);

        // Then
        assertThat(pending("reason")).singleElement().asString().contains("upload through 2025-12-10");
        assertThat(holding()).isEqualTo(10.0);
        assertThat(recordedTrades()).isZero();
    }

    @Test
    void importTrades_whenHandOpeningIsOnTheBuyDate_recordsTheBuyAfterTheOpening() {
        // Given
        opening(10);

        // When
        importCoveredFile(tradebook(equity(OPENING, "buy", 5, 100, "BUY1", "BUY1")),
                OPENING, OPENING)
                .expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 recorded, 0 already recorded"));

        // Then
        assertThat(pending("status")).isEmpty();
        assertThat(holding()).isEqualTo(15.0);
    }

    @Test
    void importTrades_whenPreviouslyPerformedBonusAndSaleMatch_retiresOpeningAndRebuildsLaterSale() {
        applyBonusForOtherHolder();
        opening(150);
        trade(HOLDER, "2020-06-01", "SELL", 30);
        int priorCorrections = corrections();

        importCoveredFile(backfill(), "2017-01-01", "2020-03-31").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Opening backfill: 2 recorded"));

        assertRetired(2, 120.0);
        assertThat(jdbc().queryForObject("SELECT buy_date FROM portfolio.trade_outcomes WHERE email = ? "
                + "AND sell_date = DATE '2020-06-01'", LocalDate.class, USER)).isEqualTo(LocalDate.of(2017, 5, 1));
        assertThat(corrections() - priorCorrections).isEqualTo(1);
    }

    @Test
    void importTrades_whenFirstStagedBuyAloneCannotFundLaterSale_rebuildsAfterBothBuys() {
        applyBonusForOtherHolder();
        opening(150);
        trade(HOLDER, "2020-06-01", "SELL", 30);
        // The first buy and its bonus give only 20 units. Together the buys and bonus give 150.
        byte[] trades = tradebook(equity("2017-05-01", "buy", 10, 100, "BUY1", "BUY1"),
                equity("2017-06-01", "buy", 65, 100, "BUY2", "BUY2"));

        importCoveredFile(trades, "2017-01-01", "2020-03-31").expectStatus().isEqualTo(200);

        assertRetired(2, 120.0);
    }

    @Test
    void importTrades_whenBackfillIsMissingTheSale_keepsTheOpeningAndReportsBothQuantities() {
        applyBonusForOtherHolder();
        opening(150);

        importCoveredFile(tradebook(equity("2017-05-01", "buy", 100, 100, "BUY1", "BUY1")),
                "2017-01-01", "2020-03-31")
                .expectStatus().isEqualTo(200);

        assertThat(pending("reason")).singleElement().asString().contains("derived 200", "opening states 150");
        assertThat(recordedTrades()).isZero();
        assertThat(holding()).isEqualTo(150.0);
    }

    @Test
    void importTrades_whenOpeningsSumToTheDerivedQuantity_voidsBothOpenings() {
        applyBonusForOtherHolder();
        opening(100);
        opening(50);

        importCoveredFile(backfill(), "2017-01-01", "2020-03-31").expectStatus().isEqualTo(200);

        assertRetired(2, 150.0);
        assertThat(jdbc().queryForObject("SELECT count(*) FROM portfolio.security_movements WHERE email = ? AND voided",
                Integer.class, USER)).isEqualTo(2);
    }

    @Test
    void importTrades_whenCoverageEndsBeforeTheCheckpoint_leavesRowsHeld() {
        applyBonusForOtherHolder();
        opening(150);

        importCoveredFile(backfill(), "2017-01-01", "2019-12-31").expectStatus().isEqualTo(200);

        assertThat(pending("reason")).hasSize(2).allMatch(reason -> reason.contains("upload through 2020-03-31"));
        assertThat(holding()).isEqualTo(150.0);
    }

    @Test
    void importTrades_whenDerivedQuantityDiffers_rollsBackTransactionsAndLedger() {
        String action = applyBonusForOtherHolder();
        opening(250);

        importCoveredFile(tradebook(equity("2017-05-01", "buy", 100, 100, "BUY1", "BUY1")),
                "2017-01-01", "2020-03-31")
                .expectStatus().isEqualTo(200);

        assertThat(pending("reason")).singleElement().asString().contains("derived 200", "opening states 250");
        assertThat(ledgerRows(action)).isZero();
        assertThat(holding()).isEqualTo(250.0);
        assertThat(recordedTrades()).isZero();
    }

    @Test
    void importTrades_whenActionWasPerformedForAnotherHolder_namesItForThisHolder() {
        String action = applyBonusForOtherHolder();
        opening(200);

        importCoveredFile(tradebook(equity("2017-05-01", "buy", 100, 100, "BUY1", "BUY1")),
                "2017-01-01", "2020-03-31")
                .expectStatus().isEqualTo(200);

        assertRetired(1, 200.0);
        assertThat(ledgerRows(action)).isEqualTo(1);
    }

    @Test
    void release_whenDueBonusHasSinceBeenPerformed_retriesTheCheckpoint() {
        trade(OTHER, "2017-04-01", "BUY", 10);
        CorporateActionEntity bonus = bonus();
        opening(150);

        importCoveredFile(backfill(), "2017-01-01", "2020-03-31").expectStatus().isEqualTo(200);

        assertThat(pending("reason")).hasSize(2).allMatch(reason -> reason.contains("bonus") && reason.contains("2018-06-01"));
        assertThat(recordedTrades()).isZero();
        assertThat(ledgerRows(bonus.getId())).isZero();
        assertThat(holding()).isEqualTo(150.0);
        corporate.performPendingCorporateAction(USER, bonus, BrokerName.ZERODHA);
        client.post().uri("/api/v1/me/portfolio/pending-trades/release").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200);

        assertRetired(2, 150.0);
    }

    @Test
    void voidMovement_whenBackfillIsWaiting_releasesItsTradesAfterTheVoid() {
        opening(150);
        importCoveredFile(tradebook(equity("2017-05-01", "buy", 100, 100, "BUY1", "BUY1")),
                "2017-01-01", "2019-12-31")
                .expectStatus().isEqualTo(200);
        String id = jdbc().queryForObject("SELECT id FROM portfolio.security_movements WHERE email = ?", String.class, USER);

        client.post().uri(MOVEMENTS + "/" + id + "/void").header("Authorization", "Bearer " + generateToken(USER)).exchange()
                .expectStatus().isEqualTo(200);

        assertRetired(1, 100.0);
    }

    @Test
    void importTrades_whenRebuildIsRefused_leavesOpeningRowsAndLedgerUntouched() {
        String action = applyBonusForOtherHolder();
        opening(150);
        withOpeningTrigger("RAISE EXCEPTION 'forced checkpoint refusal' USING ERRCODE = '23514';", () ->
                importCoveredFile(backfill(), "2017-01-01", "2020-03-31").expectStatus().isEqualTo(200));

        assertThat(pending("status")).containsExactly("PENDING", "PENDING");
        assertThat(pending("reason")).allMatch(reason -> reason.contains("forced checkpoint refusal"));
        assertThat(holding()).isEqualTo(150.0);
        assertThat(ledgerRows(action)).isZero();
    }

    @Test
    void importTrades_whenStagingSale_keepsGainsUnchangedUntilRebuild() {
        applyBonusForOtherHolder();
        opening(150);
        List<ChargeScheduleEntity> cards = stageChargeCards();
        chargeResolver.evictAll();
        try {
            withOpeningTrigger("""
                    IF NOT EXISTS (SELECT 1 FROM portfolio.profit_and_loss
                        WHERE email = NEW.email AND account_holder_id = NEW.account_holder_id AND financial_year = '2019-2020'
                          AND (realised_profits_json::jsonb #>> '{yearlyChargeSummary,amountByCode,BROKERAGE}')::numeric = 20) THEN
                        RAISE EXCEPTION 'sale charges missing before rebuild' USING ERRCODE = '23514';
                    END IF;
                    IF EXISTS (SELECT 1 FROM portfolio.profit_and_loss
                        WHERE email = NEW.email AND account_holder_id = NEW.account_holder_id
                          AND realised_profits_json::jsonb -> 'gainsByAssetAndSegment' <> '{}'::jsonb) THEN
                        RAISE EXCEPTION 'sale gains written before rebuild' USING ERRCODE = '23514';
                    END IF;
                    """, () -> importCoveredFile(backfill(), "2017-01-01", "2020-03-31").expectStatus().isEqualTo(200));
        } finally {
            schedules.deleteAll(cards);
            chargeResolver.evictAll();
        }

        assertRetired(2, 150.0);
        assertThat(jdbc().queryForObject("""
                SELECT ((realised_profits_json::jsonb #>> '{gainsByAssetAndSegment,EQUITY,DELIVERY,profit}')::numeric)
                    = (SELECT sum(net_profit) FROM portfolio.trade_outcomes WHERE email = ?)
                FROM portfolio.profit_and_loss WHERE email = ? AND account_holder_id = ? AND financial_year = '2019-2020'
                """, Boolean.class, USER, USER, holderId(USER, HOLDER))).isTrue();
    }

    private List<ChargeScheduleEntity> stageChargeCards() {
        ChargeScheduleEntity broker = card("IT_OPENING_BROKER", flatSaleRule("BROKERAGE", ChargeCategory.BROKERAGE, 20.0));
        broker.setBrokerName(BrokerName.ZERODHA);
        broker.setAssetType(AssetType.EQUITY);
        broker.setSegment(TradeSegment.DELIVERY);
        ChargeRule noStatutoryCharge = flatSaleRule("STAMP_DUTY", ChargeCategory.STATUTORY, 0.0);
        noStatutoryCharge.setEligibility("false");
        return schedules.saveAll(List.of(broker, card("IT_OPENING_STATUTORY", noStatutoryCharge)));
    }

    private static ChargeScheduleEntity card(String code, ChargeRule rule) {
        ChargeScheduleEntity schedule = new ChargeScheduleEntity();
        schedule.setScheduleCode(code);
        schedule.setStartDate(LocalDate.of(2019, 4, 1));
        schedule.setEndDate(LocalDate.of(2020, 3, 31));
        schedule.setStatus(EntityStatus.ACTIVE);
        schedule.setRules(new ArrayList<>(List.of(rule)));
        return schedule;
    }

    private static ChargeRule flatSaleRule(String code, ChargeCategory category, double amount) {
        ChargeRule rule = new ChargeRule();
        rule.setCode(code);
        rule.setDisplayName(code);
        rule.setCategory(category);
        rule.setBasis(ChargeBasis.FLAT);
        rule.setSide(ChargeSide.BOTH);
        rule.setEvents(Set.of(ChargeEvent.SELL));
        rule.setFlatAmount(amount);
        rule.setRounding(RoundingPolicy.HALF_UP_2);
        rule.setActive(true);
        rule.setOrder(10);
        return rule;
    }

    private void withOpeningTrigger(String body, Runnable test) {
        JdbcTemplate jdbc = jdbc();
        jdbc.execute("CREATE FUNCTION portfolio.check_opening_stage() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + body + " RETURN NEW; END; $$");
        jdbc.execute("CREATE TRIGGER check_opening_stage BEFORE UPDATE OF voided ON portfolio.security_movements "
                + "FOR EACH ROW WHEN (NEW.voided AND NOT OLD.voided) EXECUTE FUNCTION portfolio.check_opening_stage()");
        try {
            test.run();
        } finally {
            jdbc.execute("DROP TRIGGER check_opening_stage ON portfolio.security_movements");
            jdbc.execute("DROP FUNCTION portfolio.check_opening_stage()");
        }
    }

    private String applyBonusForOtherHolder() {
        trade(OTHER, "2017-04-01", "BUY", 10);
        CorporateActionEntity bonus = bonus();
        corporate.performPendingCorporateAction(USER, bonus, BrokerName.ZERODHA);
        return bonus.getId();
    }

    private CorporateActionEntity bonus() {
        CorporateActionEntity bonus = new CorporateActionEntity();
        bonus.setStockCode("INFY");
        bonus.setStockName("Infosys");
        bonus.setType(CorporateActionType.BONUS);
        bonus.setAssetType(AssetType.EQUITY);
        bonus.setExDate(LocalDate.of(2018, 6, 1));
        bonus.setRecordDate(LocalDate.of(2018, 6, 1));
        bonus.setAllotmentDate(LocalDate.of(2018, 6, 1));
        bonus.setRatio("1:1");
        bonus.setPriority(1);
        return actions.save(bonus);
    }

    private void statementOpening() {
        jdbc().update("UPDATE portfolio.broker_import_starts SET starts_on = DATE '2025-12-11' WHERE email = ?", USER);
        opening(10, "2025-12-10", "HOLDINGS_STATEMENT");
    }

    private LocalDate importStart() {
        return jdbc().queryForObject("SELECT starts_on FROM portfolio.broker_import_starts WHERE email = ?", LocalDate.class, USER);
    }

    private void opening(int quantity) {
        opening(quantity, OPENING, "HAND");
    }

    private void opening(int quantity, String date, String source) {
        client.post().uri(MOVEMENTS).header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.ofEntries(Map.entry("brokerName", "ZERODHA"), Map.entry("accountHolderId", holderId(USER, HOLDER)), Map.entry("assetType", "EQUITY"), Map.entry("stockCode", "INFY"), Map.entry("stockName", "Infosys"), Map.entry("isin", isinFor("INFY")), Map.entry("direction", "CREDIT"), Map.entry("reasonCode", "OPENING_POSITION"), Map.entry("quantity", quantity), Map.entry("movementDate", date), Map.entry("openingSource", source), Map.entry("costUnknown", true), Map.entry("acquisitionDate", "2019-01-01"), Map.entry("acquisitionDateBound", "ON_OR_BEFORE"), Map.entry("acquisitionMode", "GIFT")))
                .exchange().expectStatus().isEqualTo(201);
    }

    private void trade(String holder, String date, String side, int quantity) {
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("stockCode", "INFY", "brokerName", "ZERODHA", "accountHolderId", holderId(USER, holder), "assetType", "EQUITY", "exchangeName", "NSE", "transactionType", side, "transactionDate", date, "quantity", quantity, "price", 150, "segment", "DELIVERY"))
                .exchange().expectStatus().isEqualTo(200);
    }

    private static byte[] backfill() {
        return tradebook(equity("2017-05-01", "buy", 100, 100, "BUY1", "BUY1"),
                equity("2019-05-01", "sell", 50, 150, "SELL1", "SELL1"));
    }

    private void assertRetired(int rows, double remaining) {
        assertThat(pending("status")).as("checkpoint reasons %s", pending("reason"))
                .hasSize(rows).allMatch("RECORDED"::equals);
        assertThat(holding()).isEqualTo(remaining);
        assertThat(jdbc().queryForObject("SELECT count(*) FROM portfolio.security_movements WHERE email = ? AND NOT voided",
                Integer.class, USER)).isZero();
    }

    private int recordedTrades() {
        return jdbc().queryForObject("SELECT count(*) FROM portfolio.transactions WHERE email = ? AND account_holder_id = ?",
                Integer.class, USER, holderId(USER, HOLDER));
    }

    private int corrections() {
        return jdbc().queryForObject("SELECT count(*) FROM portfolio.holding_corrections WHERE email = ? AND account_holder_id = ?",
                Integer.class, USER, holderId(USER, HOLDER));
    }

    private int ledgerRows(String action) {
        return jdbc().queryForObject("SELECT count(*) FROM portfolio.applied_corporate_actions WHERE corporate_action_id = ?"
                + " AND account_holder_id = ?", Integer.class, action, holderId(USER, HOLDER));
    }

    private double holding() {
        return jdbc().queryForObject("SELECT sum(quantity) FROM portfolio.assets WHERE email = ? AND account_holder_id = ?",
                Double.class, USER, holderId(USER, HOLDER));
    }

    private List<String> pending(String column) {
        return jdbc().queryForList("SELECT " + column + " FROM portfolio.pending_trades WHERE email = ? ORDER BY file_row",
                String.class, USER);
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(postgresDataSource);
    }

    private void setStart() {
        String body = "{\"brokerName\":\"ZERODHA\",\"accountHolderId\":\"" + holderId(USER, HOLDER)
                + "\",\"startsOn\":\"" + LocalDate.of(2016, 1, 1) + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + generateToken(USER)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        send(request, 200);
    }

    private static String send(HttpRequest request, int expectedStatus) {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
            return response.body();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private ResponseSpec importCoveredFile(byte[] file, String from, String to) {
        return client.post().uri("/api/v1/me/portfolio/transactions/broker-imports")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", file).with("brokerName", "ZERODHA").with("accountHolderId", holderId(USER, HOLDER)).with("coversFrom", from).with("coversTo", to).parts())
                .exchange();
    }

    static String[] equity(String date, String side, double quantity, double price, String tradeId, String orderId) {
        return new String[] {"INFY", isinFor("INFY"), date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), tradeId, orderId, date + "T10:15:30"};
    }

    static byte[] tradebook(String[]... rows) {
        return workbook(HEADER, Arrays.asList(rows));
    }

    /** Zerodha's layout: rows 1 – 14 above the header (a client line among them), header on row 15, cells from column B. */
    private static byte[] workbook(String[] header, List<String[]> rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Equity");
            Row client = sheet.createRow(6);
            client.createCell(1).setCellValue("Client ID");
            client.createCell(2).setCellValue("XX0000");
            Row head = sheet.createRow(14);
            for (int column = 0; column < header.length; column++) {
                head.createCell(column + 1).setCellValue(header[column]);
            }
            for (int index = 0; index < rows.size(); index++) {
                Row row = sheet.createRow(15 + index);
                String[] cells = rows.get(index);
                for (int column = 0; column < cells.length; column++) {
                    write(row, column + 1, column, cells[column]);
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Row row, int cellIndex, int column, String value) {
        switch (column) {
            case 7 -> row.createCell(cellIndex).setCellValue(Boolean.parseBoolean(value));
            case 8, 9 -> row.createCell(cellIndex).setCellValue(Double.parseDouble(value));
            default -> row.createCell(cellIndex).setCellValue(value);
        }
    }
}
