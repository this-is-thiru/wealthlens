package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.HeldTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.HeldTradeRepository;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A broker-import row resembling a trade entered by hand is held for the owner's answer (W-440e1; D-1063 C16 C17, D-1064). The
 * workbooks are Zerodha's layout, as {@link BrokerImportIntegrationTest} builds them, with made-up ISINs and ids. The margin is the
 * owner's 0.05 (C17): 100.50 entered by hand and 100.45 in the file are one trade; 100.44 is another.
 */
class HeldTradeIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "held-trade@example.com";
    private static final String OTHER = "held-trade-other@example.com";
    private static final String ADMIN = "held-trade-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String ACME_ISIN = "INE000A01011";
    private static final String BETA_ISIN = "INE000B01019";
    private static final String[] HEADER = {"Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type", "Auction",
        "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time"};

    @Autowired
    private HeldTradeRepository heldTradeRepository;

    @Autowired
    private CorporateActionService corporateActionService;

    @BeforeEach
    void registerTheInstrumentsAndTheStart() {
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(alias(ACME_ISIN, "ACME"), alias(BETA_ISIN, "BETA"))))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
        send("PUT", USER, "/api/v1/me/portfolio/broker-import-starts",
                "{\"brokerName\":\"ZERODHA\",\"accountHolder\":\"" + HOLDER + "\",\"startsOn\":\"2025-04-01\"}").statusCode(200);
    }

    @Test
    void importTrades_whenARowResemblesATradeEnteredByHand_holdsItAndRecordsTheRest() {
        // Given — 100.50 by hand; the file writes 100.45, 0.05 apart
        String byHand = enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        byte[] file = tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), beta("2025-05-02", "buy", 3, 50, "T2"));

        // When
        importFile(file).statusCode(200).body(containsString("1 recorded, 0 already recorded"))
                .body(containsString("1 held for your answer"));

        // Then — BETA recorded; the ACME row held, naming the trade it resembles
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getStockCode).containsExactlyInAnyOrder("ACME", "BETA");
        List<HeldTradeEntity> held = heldOf(USER);
        assertThat(held).singleElement().satisfies(row -> {
            assertThat(row.getStatus()).isEqualTo(HeldTradeStatus.HELD);
            assertThat(row.getResemblesId()).isEqualTo(byHand);
            assertThat(row.getFileRow()).isEqualTo(16);
            assertThat(row.getReason()).contains(byHand).contains("100.5");
        });
        JsonPath page = JsonPath.from(send("GET", USER, "/api/v1/me/portfolio/held-trades", null).statusCode(200).body());
        assertThat(page.getList("content.id")).containsExactly(held.getFirst().getId());
        assertThat(page.getString("content[0].status")).isEqualTo("HELD");
    }

    @Test
    void importTrades_whenThePricesAreTheMarginApartInBinary_holdsIt() {
        // Given — 250.30 − 250.25 is 0.05 written, but 0.0500000000000114 as doubles subtract
        enterByHand("BETA", "BUY", 2, 250.30, "2025-05-02");

        // When / Then
        importFile(tradebook(beta("2025-05-02", "buy", 2, 250.25, "T1"))).statusCode(200).body(containsString("1 held"));
    }

    @Test
    void importTrades_whenThePriceDiffersByMoreThanTheMargin_recordsIt() {
        // Given — 100.50 by hand; the file writes 100.44, 0.06 apart
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");

        // When / Then
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.44, "T1"))).statusCode(200).body(containsString("1 recorded"));
        assertThat(transactionsOf(USER)).hasSize(2);
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenTheSideDateOrQuantityDiffers_recordsIt() {
        // Given — one field apart each
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        byte[] file = tradebook(acme("2025-05-03", "buy", 10, 100.50, "T1"), acme("2025-05-02", "buy", 11, 100.50, "T2"));

        // When / Then
        importFile(file).statusCode(200).body(containsString("2 recorded"));
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenTheTradeIsACorporateActionsOrAnImportsOwn_recordsIt() {
        // Given — a bonus row and an earlier import's row, each matching the file's rows but entered by neither hand nor upload
        TransactionEntity bonus = new TransactionEntity();
        bonus.setEmail(USER);
        bonus.setStockCode("ACME");
        bonus.setBrokerName(BrokerName.ZERODHA);
        bonus.setAccountHolder(HOLDER);
        bonus.setAssetType(AssetType.EQUITY);
        bonus.setTransactionType(TransactionType.BUY);
        bonus.setQuantity(10.0);
        bonus.setPrice(0);
        bonus.setTransactionDate(LocalDate.of(2025, 5, 2));
        bonus.setCorporateActionType(CorporateActionType.BONUS);
        transactionRepository.save(bonus);
        importFile(tradebook(beta("2025-05-02", "buy", 3, 50, "T1"))).statusCode(200);

        // When — the same BETA trade under another order id, and an ACME buy at 0.05 against the bonus's 0
        importFile(tradebook(acme("2025-05-02", "buy", 10, 0.05, "T2"), beta("2025-05-02", "buy", 3, 50, "T3")))
                .statusCode(200).body(containsString("2 recorded"));

        // Then
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenATemplateUploadRowResembles_holdsIt() {
        // Given — a row the template upload recorded carries the upload's key
        String uploaded = enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        TransactionEntity row = transactionRepository.findById(uploaded).orElseThrow();
        row.setIdempotencyKey("upload-trade:made-up:1");
        transactionRepository.save(row);

        // When / Then
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.50, "T1"))).statusCode(200).body(containsString("1 held"));
        assertThat(heldOf(USER)).singleElement().extracting(HeldTradeEntity::getResemblesId).isEqualTo(uploaded);
    }

    @Test
    void importTrades_whenALaterRowIsOfAHeldStock_holdsItWaitingAndRecordsNoSale() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        byte[] file = tradebook(acme("2025-06-10", "sell", 4, 120, "T2"), acme("2025-05-02", "buy", 10, 100.45, "T1"));

        // When
        importFile(file).statusCode(200).body(containsString("0 recorded")).body(containsString("2 held"));

        // Then — the sale waits; the lot entered by hand is whole
        assertThat(heldOf(USER)).extracting(HeldTradeEntity::getStatus).containsExactly(HeldTradeStatus.HELD, HeldTradeStatus.WAITING);
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(10.0);
    }

    @Test
    void whileARowIsHeld_importUploadAndV1AreRefusedAndV2OnlyForItsStock() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).statusCode(200);

        // When / Then
        importFile(tradebook(beta("2025-05-03", "buy", 1, 50, "T9"))).statusCode(400)
                .body("detail", containsString("1 imported trades are held")).body("detail", containsString("importing"));
        given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "trades.xlsx", new byte[] {1})
                .post("/api/v1/me/portfolio/transactions/uploads?quarter=Q1").then().statusCode(400)
                .body("detail", containsString("uploading transactions"));
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(trade("BETA", "BUY", 1, 50, "2025-05-03")).post("/api/v1/me/portfolio/transaction").then().statusCode(400)
                .body("detail", containsString("adding a transaction"));
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(trade("ACME", "BUY", 1, 90, "2025-05-03")).post("/api/v1/me/portfolio/transaction/v2").then().statusCode(400)
                .body("detail", containsString("ACME with ZERODHA for " + HOLDER));
        enterByHand("BETA", "BUY", 1, 50, "2025-05-03");
    }

    @Test
    void answer_whenTheSameTrade_dropsTheRowRecordsTheWaitingSaleAndTheFileSentAgainRecordsNothing() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        byte[] file = tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-06-10", "sell", 4, 120, "T2"));
        importFile(file).statusCode(200);

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "SAME_TRADE").statusCode(200).body(containsString("dropped"))
                .body(containsString("1 waiting rows recorded"));

        // Then — the sale took 4 of the lot entered by hand; the file again records nothing
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(6.0);
        assertThat(transactionsOf(USER)).hasSize(2);
        assertThat(heldOf(USER)).extracting(HeldTradeEntity::getStatus).containsExactly(HeldTradeStatus.SAME_TRADE);
        importFile(file).statusCode(200).body(containsString("0 recorded, 2 already recorded"));
    }

    @Test
    void answer_whenADifferentTrade_recordsItThenTheWaitingRows() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-06-10", "sell", 4, 120, "T2"))).statusCode(200);

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").statusCode(200).body(containsString("recorded"));

        // Then — 10 by hand, 10 imported, 4 sold
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(16.0);
        assertThat(transactionsOf(USER)).hasSize(3);
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void answer_whenAWaitingRowResemblesAnotherTradeEnteredByHand_holdsItInItsTurn() {
        // Given — two trades by hand; the file's second waits behind its first
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        String second = enterByHand("ACME", "BUY", 5, 101, "2025-05-20");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-05-20", "buy", 5, 101.02, "T2"))).statusCode(200);

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").statusCode(200)
                .body(containsString("0 waiting rows recorded")).body(containsString("is held"));

        // Then
        assertThat(heldOf(USER)).singleElement().satisfies(row -> {
            assertThat(row.getStatus()).isEqualTo(HeldTradeStatus.HELD);
            assertThat(row.getResemblesId()).isEqualTo(second);
        });
    }

    @Test
    void answer_whenTheRowWaitsOrIsAnotherUsers_refusesIt() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-06-10", "sell", 4, 120, "T2"))).statusCode(200);
        List<HeldTradeEntity> held = heldOf(USER);

        // When / Then
        answer(USER, held.get(1).getId(), "SAME_TRADE").statusCode(400).body(containsString("waits behind a held ACME row"));
        answer(OTHER, held.getFirst().getId(), "SAME_TRADE").statusCode(400).body(containsString("No held trade"));
        assertThat(heldOf(USER)).extracting(HeldTradeEntity::getStatus).containsExactly(HeldTradeStatus.HELD, HeldTradeStatus.WAITING);
    }

    @Test
    void answer_whenAWaitingRowIsRefusedOnRelease_holdsItWithTheRefusal() {
        // Given — the waiting sale of 15 has only the 10 entered by hand once the imported buy is dropped
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-06-10", "sell", 15, 120, "T2"))).statusCode(200);

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "SAME_TRADE").statusCode(200)
                .body(containsString("0 waiting rows recorded")).body(containsString("is held: Not recorded on release"));

        // Then
        assertThat(heldOf(USER)).extracting(HeldTradeEntity::getStatus)
                .containsExactly(HeldTradeStatus.SAME_TRADE, HeldTradeStatus.HELD);
        assertThat(heldOf(USER).get(1).getResemblesId()).isNull();
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(10.0);
    }

    @Test
    void answer_whenV2RefusesTheAnsweredRow_keepsItHeld() {
        // Given — everything bought by hand was sold by hand; the file's sale resembles that sale
        enterByHand("ACME", "BUY", 10, 100, "2025-05-01");
        enterByHand("ACME", "SELL", 10, 120, "2025-06-10");
        importFile(tradebook(acme("2025-06-10", "sell", 10, 120.02, "T1"))).statusCode(200).body(containsString("1 held"));

        // When / Then — a second sale of 10 has no lot
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").statusCode(400).body(containsString("it stays held"));
        assertThat(heldOf(USER)).singleElement().extracting(HeldTradeEntity::getStatus).isEqualTo(HeldTradeStatus.HELD);
    }

    @Test
    void answer_whenAReleaseWasCutShort_letsTheFirstWaitingRowBeAnswered() {
        // Given — the held row gone with its waiting rows left, as a release stopped part-way leaves them
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-05-20", "buy", 2, 99, "T2"),
                acme("2025-06-10", "sell", 4, 120, "T3"))).statusCode(200);
        heldTradeRepository.delete(heldOf(USER).getFirst());
        List<HeldTradeEntity> waiting = heldOf(USER);

        // When / Then — the second waiting row still waits behind the first
        answer(USER, waiting.get(1).getId(), "DIFFERENT_TRADE").statusCode(400).body(containsString("waits behind"));
        answer(USER, waiting.getFirst().getId(), "DIFFERENT_TRADE").statusCode(200).body(containsString("1 waiting rows recorded"));
        assertThat(heldOf(USER)).isEmpty();
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(8.0);
    }

    @Test
    void performPendingCorporateActions_whenTheStockHasHeldRows_refusesThem() {
        // Given — a split of ACME in the quarter, and a held ACME row
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("ACME");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRatio("1:2");
        split.setRecordDate(LocalDate.of(2025, 6, 20));
        corporateActionRepository.save(split);
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).statusCode(200);

        // When / Then
        send("PUT", USER, "/api/v1/me/corporate-actions/perform", "{\"month\":\"APRIL\",\"year\":2025,\"brokerName\":\"ZERODHA\"}")
                .statusCode(400).body(containsString("ACME with ZERODHA has imported trades held"));
    }

    @Test
    void performCorporateAction_whenANameChangeReachesAHeldRow_renamesIt() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).statusCode(200);
        CorporateActionDto rename = new CorporateActionDto();
        rename.setStockCode("ACME");
        rename.setStockName("Acme Ltd");
        rename.setType(CorporateActionType.NAME_OR_SYMBOL_CHANGE);
        rename.setToStockCode("ACMEX");
        rename.setToStockName("Acme Extra Ltd");
        rename.setRecordDate(LocalDate.of(2025, 7, 1));
        rename.setExDate(LocalDate.of(2025, 7, 1));

        // When
        corporateActionService.performCorporateAction(rename);

        // Then
        assertThat(heldOf(USER)).singleElement().satisfies(row -> {
            assertThat(row.getStockCode()).isEqualTo("ACMEX");
            assertThat(row.getStockName()).isEqualTo("Acme Extra Ltd");
        });
    }

    private String enterByHand(String stockCode, String side, double quantity, double price, String date) {
        List<String> before = transactionsOf(USER).stream().map(TransactionEntity::getId).toList();
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(trade(stockCode, side, quantity, price, date)).post("/api/v1/me/portfolio/transaction/v2").then().statusCode(200);
        return transactionsOf(USER).stream().map(TransactionEntity::getId).filter(id -> !before.contains(id)).findFirst().orElseThrow();
    }

    private static Map<String, Object> trade(String stockCode, String side, double quantity, double price, String date) {
        Map<String, Object> trade = new HashMap<>();
        trade.put("stockCode", stockCode);
        trade.put("stockName", stockCode + " Ltd");
        trade.put("exchangeName", "NSE");
        trade.put("brokerName", "ZERODHA");
        trade.put("accountHolder", HOLDER);
        trade.put("accountType", "SELF");
        trade.put("assetType", "EQUITY");
        trade.put("transactionType", side);
        trade.put("quantity", quantity);
        trade.put("price", price);
        trade.put("transactionDate", date);
        return trade;
    }

    private ValidatableResponse importFile(byte[] file) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "tradebook.xlsx", file)
                .multiPart("brokerName", "ZERODHA").multiPart("accountHolder", HOLDER).multiPart("accountType", "SELF")
                .post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private ValidatableResponse answer(String email, String id, String answer) {
        return given().header("Authorization", "Bearer " + generateToken(email)).contentType(ContentType.JSON)
                .body(Map.of("answer", answer)).post("/api/v1/me/portfolio/held-trades/" + id + "/answers").then();
    }

    /** Sent through {@link HttpClient}: a RestAssured call other than POST throws inside its Groovy dispatch in this suite. */
    private Answer send(String method, String email, String path, String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port + path))
                .header("Authorization", "Bearer " + generateToken(email)).header("Content-Type", "application/json");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        try (HttpClient client = HttpClient.newHttpClient()) {
            return new Answer(client.send(request.build(), HttpResponse.BodyHandlers.ofString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private record Answer(HttpResponse<String> response) {

        Answer statusCode(int expected) {
            assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
            return this;
        }

        Answer body(org.hamcrest.Matcher<String> matcher) {
            org.hamcrest.MatcherAssert.assertThat(response.body(), matcher);
            return this;
        }

        String body() {
            return response.body();
        }
    }

    private static String[] acme(String date, String side, double quantity, double price, String id) {
        return row("ACME", ACME_ISIN, date, side, quantity, price, id);
    }

    private static String[] beta(String date, String side, double quantity, double price, String id) {
        return row("BETA", BETA_ISIN, date, side, quantity, price, id);
    }

    private static String[] row(String symbol, String isin, String date, String side, double quantity, double price, String id) {
        return new String[] {symbol, isin, date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity), String.valueOf(price), id,
            "O" + id, date + "T10:15:30"};
    }

    /** Zerodha's layout: the header on row 15, cells from column B, so the first trade is row 16. */
    private static byte[] tradebook(String[]... rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Equity");
            Row head = sheet.createRow(14);
            for (int column = 0; column < HEADER.length; column++) {
                head.createCell(column + 1).setCellValue(HEADER[column]);
            }
            List<String[]> all = Arrays.asList(rows);
            for (int index = 0; index < all.size(); index++) {
                Row row = sheet.createRow(15 + index);
                String[] cells = all.get(index);
                for (int column = 0; column < cells.length; column++) {
                    switch (column) {
                        case 7 -> row.createCell(column + 1).setCellValue(Boolean.parseBoolean(cells[column]));
                        case 8, 9 -> row.createCell(column + 1).setCellValue(Double.parseDouble(cells[column]));
                        default -> row.createCell(column + 1).setCellValue(cells[column]);
                    }
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, Object> alias(String isin, String stockCode) {
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", "ISIN");
        alias.put("brokerName", null);
        alias.put("value", isin);
        alias.put("stockCode", stockCode);
        return alias;
    }

    private List<HeldTradeEntity> heldOf(String email) {
        return heldTradeRepository.findAll().stream().filter(row -> email.equals(row.getEmail()))
                .sorted(Comparator.comparing(HeldTradeEntity::getExecutedAt).thenComparing(HeldTradeEntity::getFileRow)).toList();
    }

    private List<TransactionEntity> transactionsOf(String email) {
        return transactionRepository.findAll().stream().filter(trade -> email.equals(trade.getEmail())).toList();
    }

    private List<AssetEntity> lotsOf(String email) {
        return portfolioRepository.findAll().stream().filter(lot -> email.equals(lot.getEmail()) && lot.getQuantity() > 0).toList();
    }
}
