package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.assertj.core.data.Offset;
import org.hamcrest.Matcher;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A Zerodha tradebook imported through V2 (W-440c1, D-1057, D-1058). The workbooks are built here in the layout the owner's samples
 * show — 14 rows above the header, the header and data from column B, dates and times as text, quantity and price as numbers,
 * {@code Auction} a boolean — with made-up ISINs, ids and codes; no sample row is copied. Every refusal refuses the whole file
 * (C3a), so each refusal case checks that nothing was recorded.
 */
class BrokerImportIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "broker-import@example.com";
    private static final String ADMIN = "broker-import-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String ACME_ISIN = "INE000A01011";
    private static final String FUND_ISIN = "INF000A01AB1";
    private static final String ACME_SCRIP = "500000";
    private static final String FYERS_HEADER = "Symbol name,Symbol code,Date & time,Side,Product type,Qty,Traded price,Total value,"
            + "Segment,Exchange order ID,OMS order ID";
    private static final String FUND_SCRIP = "F000A01AB1";
    private static final String UPSTOX_NOTICE = "From 19-Jul-2025, our Broking operations were transitioned from RKSV Commodities India"
            + " Pvt. Ltd. to Upstox Securities Pvt. Ltd.";
    private static final String[] FUND_HEADER_A = {"Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code", "Instrument Type",
        "Trade Num", "Trade Time", "Side", "Quantity", "Price", "Multiply", "Strike Price", "Expiry"};
    private static final String[] FUND_HEADER_B = {"Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code", "Instrument Type",
        "Strike Price", "Expiry", "Trade Num", "Trade Time", "Side", "Quantity", "Price"};
    private static final LocalDate START = LocalDate.of(2025, 4, 1);
    private static final String[] UPSTOX_HEADER = {"Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code", "Instrument Type",
        "Trade Num", "Trade Time", "Side", "Quantity", "Price"};
    private static final String[] HEADER = {"Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type", "Auction",
        "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time"};
    private static final String IPO_A_SYMBOL = "IPOA";
    private static final String IPO_A_ISIN = "INE000B01011";
    private static final String IPO_B_SYMBOL = "IPOB";
    private static final String IPO_B_ISIN = "INE000C01011";
    private static final String DIFFERENCES = "/api/v1/admin/portfolio/users/{email}/holding-rebuild/differences";

    @Autowired
    private PendingTradeRepository pendingTradeRepository;

    @Autowired
    private CorporateActionLegRepository corporateActionLegRepository;

    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    @BeforeEach
    void registerTheInstruments() {
        Map<String, Object> scripCode = alias(ACME_SCRIP, "ACME");
        scripCode.put("kind", "SCRIP_CODE");
        scripCode.put("brokerName", "UPSTOX");
        Map<String, Object> fundCode = alias(FUND_SCRIP, "ACME_FUND");
        fundCode.put("kind", "SCRIP_CODE");
        fundCode.put("brokerName", "UPSTOX");
        Map<String, Object> fyersSymbol = alias("ACME LTD", "ACME");
        fyersSymbol.put("kind", "BROKER_SYMBOL");
        fyersSymbol.put("brokerName", "FYERS");
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(alias(ACME_ISIN, "ACME"), alias(FUND_ISIN, "ACME_FUND"), scripCode, fundCode, fyersSymbol)))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    @Test
    void importTrades_whenAnUpstoxEquityFileListsNewestFirst_recordsEachInExecutionOrder() {
        // Given — Upstox writes the newest trade first
        setStart(START, "UPSTOX").statusCode(200);
        byte[] file = upstox(upstoxRow(45813, "Sell", 4, 120.25, "10000003", "14:05:00"),
                upstoxRow(45779, "Buy", 10, 100.5, "10000001", "09:30:15"));

        // When
        importFile(file, "UPSTOX").statusCode(200).body(containsString("2 recorded, 0 already recorded"));

        // Then — dates from Excel's day numbers, counted by hand from day 0 = 1899-12-30: 45779 is 2025-05-02, 45813 is 2025-06-05
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getTransactionDate)
                .containsExactlyInAnyOrder(LocalDate.of(2025, 5, 2), LocalDate.of(2025, 6, 5));
        assertThat(transactionsOf(USER)).allSatisfy(trade -> {
            assertThat(trade.getStockCode()).isEqualTo("ACME");
            assertThat(trade.getBrokerName()).isEqualTo(BrokerName.UPSTOX);
        });
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(6.0);
        importFile(file, "UPSTOX").statusCode(200).body(containsString("0 recorded, 2 already recorded"));
    }

    @Test
    void importTrades_whenAnUpstoxCellIsNotWhatLayoutCWrites_refusesTheFileNamingRowColumnAndValue() {
        // Given
        setStart(START, "UPSTOX").statusCode(200);
        Map<String, Consumer<Object[]>> mistakes = new HashMap<>();
        mistakes.put("Side", row -> row[9] = "BUY");
        mistakes.put("Exchange", row -> row[3] = "BMF");
        mistakes.put("Segment", row -> row[4] = "MF");
        mistakes.put("Instrument Type", row -> row[6] = "MF");
        mistakes.put("Amount", row -> row[2] = 1005.01);
        mistakes.put("Date", row -> row[0] = "01-05-2025");
        mistakes.put("Trade Time", row -> row[8] = "09:30");
        mistakes.put("Quantity", row -> row[10] = 2.5);
        mistakes.put("Scrip Code", row -> row[5] = "");

        mistakes.forEach((column, mistake) -> {
            Object[] row = upstoxRow(45779, "Buy", 10, 100.5, "10000001", "09:30:15");
            mistake.accept(row);

            // When / Then — the header is row 10, so the first trade is row 11
            importFile(upstox(row), "UPSTOX").statusCode(400).body("detail", containsString("Row 11, " + column + ":"));
        });
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAnUpstoxDateIsNotAWholeDayInADateCell_refusesIt() {
        // Given — a part day, and a day number in a cell not formatted as a date
        setStart(START, "UPSTOX").statusCode(200);
        Object[] partDay = upstoxRow(45779.5, "Buy", 10, 100.5, "10000001", "09:30:15");
        Object[] plainNumber = upstoxRow(45779, "Buy", 10, 100.5, "10000001", "09:30:15");
        plainNumber[0] = 45779;

        // When / Then
        importFile(upstox(partDay), "UPSTOX").statusCode(400).body("detail", containsString("Row 11, Date"));
        importFile(upstox(plainNumber), "UPSTOX").statusCode(400).body("detail", containsString("Row 11, Date"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAnUpstoxFundStatementRoundsUnits_costsEachAtItsAmountAndSellsWhatIsHeld() {
        // Given — layout B, newest first: two buys of 4.67 and 4.72 units (9.39 held), then a sale written as 9.40 units, 0.01 more
        // than held; the file writes units to 2 decimals, so each is within 0.005 of the true count, and over the 2 lots and the sale
        // the written sale can exceed what is held by up to 0.005 × 3 = 0.015 (D-1060)
        setStart(START, "UPSTOX").statusCode(200);
        byte[] file = upstoxFunds(fundRowB(45813, "Sell", 9.40, 106.5, 1000.10), fundRowB(45790, "Buy", 4.72, 105.86, 500.00),
                fundRowB(45779, "Buy", 4.67, 107.16, 500.03));

        // When
        importFile(file, "UPSTOX").statusCode(200).body(containsString("3 recorded, 0 already recorded"));

        // Then — every trade's money is its Amount (C6a), on BSE (C10a); the sale took the 9.39 held, nothing is left
        List<TransactionEntity> trades = transactionsOf(USER);
        assertThat(trades).hasSize(3).allSatisfy(trade -> assertThat(trade.getExchangeName()).isEqualTo("BSE"));
        assertThat(trades).extracting(TransactionEntity::getTotalValue).satisfiesExactlyInAnyOrder(
                total -> assertMoney(500.03, total), total -> assertMoney(500.00, total), total -> assertMoney(1000.10, total));
        assertThat(trades).filteredOn(trade -> trade.getTransactionType() == TransactionType.SELL).singleElement()
                .satisfies(sale -> assertThat(sale.getQuantity()).isCloseTo(9.39, Offset.offset(1e-9)));
        assertThat(lotsOf(USER)).isEmpty();

        // And — sent again, every row is a repeat, the sale too, though it was recorded at the units held
        importFile(file, "UPSTOX").statusCode(200).body(containsString("0 recorded, 3 already recorded"));
    }

    @Test
    void answer_whenAHeldFundBuyIsTheSameTrade_releasesTheRoundedSaleSellingWhatIsHeld() {
        // Given — the first buy entered by hand at 107.07 a unit; the file's is 500.03 / 4.67 = 107.0728…, within the owner's 0.05
        // (D-1063 C17), so it is held and the later buy and the sale written as 9.40 against 9.39 wait behind it (W-440e1)
        setStart(START, "UPSTOX").statusCode(200);
        Map<String, Object> fundBuy = new HashMap<>();
        fundBuy.put("stockCode", "ACME_FUND");
        fundBuy.put("stockName", "Acme Fund Direct Growth");
        fundBuy.put("exchangeName", "BSE");
        fundBuy.put("brokerName", "UPSTOX");
        fundBuy.put("accountHolderId", holderId(USER, HOLDER));
        fundBuy.put("assetType", "MUTUAL_FUND");
        fundBuy.put("transactionType", "BUY");
        fundBuy.put("quantity", 4.67);
        fundBuy.put("price", 107.07);
        fundBuy.put("transactionDate", "2025-05-02");
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON).body(fundBuy)
                .post("/api/v1/me/portfolio/transaction/v2").then().statusCode(200);
        byte[] file = upstoxFunds(fundRowB(45813, "Sell", 9.40, 106.5, 1000.10), fundRowB(45790, "Buy", 4.72, 105.86, 500.00),
                fundRowB(45779, "Buy", 4.67, 107.16, 500.03));
        importFile(file, "UPSTOX").statusCode(200).body(containsString("3 held"));
        String held = pendingTradeRepository.findAll().stream()
                .filter(row -> row.getStatus() == PendingTradeStatus.PENDING && row.getReasonCode() == PendingReasonCode.RESEMBLES_RECORDED)
                .findFirst().orElseThrow().getId();

        // When
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON).body(Map.of("resolution", "SAME_TRADE"))
                .post("/api/v1/me/portfolio/pending-trades/" + held + "/resolution").then().statusCode(200)
                .body(containsString("2 waiting rows recorded"));

        // Then — 4.67 by hand and 4.72 imported, 9.39 held: the sale took them all
        assertThat(lotsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAFundSaleExceedsWhatIsHeldByMoreThanRounding_holdsTheWholeSale() {
        // Given — the excess of 0.03 over 4.67 + 4.72 = 9.39 is beyond the rounding tolerance of 0.015
        setStart(START, "UPSTOX").statusCode(200);
        byte[] file = upstoxFunds(fundRowB(45813, "Sell", 9.42, 106.5, 1003.23), fundRowB(45790, "Buy", 4.72, 105.86, 500.00),
                fundRowB(45779, "Buy", 4.67, 107.16, 500.03));

        // When
        importFile(file, "UPSTOX").statusCode(200).body(containsString("2 recorded, 0 already recorded")).body(containsString("1 held for your answer"));

        // Then
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getTransactionType)
                .containsExactly(TransactionType.BUY, TransactionType.BUY);
        assertThat(pendingTradeRepository.findAll()).singleElement().satisfies(row -> {
            assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.EXCEEDS_HOLDING);
            assertThat(row.getQuantity()).isEqualTo(9.42);
        });
    }

    @Test
    void importTrades_whenAnUpstoxFundStatementIsLayoutA_recordsEachBuyOnBse() {
        // Given — layout A writes units to 3 decimals and Amount equals units × NAV
        setStart(START, "UPSTOX").statusCode(200);
        byte[] file = upstoxWorkbook(FUND_HEADER_A, List.of(fundRowA(45800, 167.227, 11.9593, 1999.9179),
                fundRowA(45780, 85.825, 11.6510, 999.9471)));

        // When / Then
        importFile(file, "UPSTOX").statusCode(200).body(containsString("2 recorded"));
        assertThat(transactionsOf(USER)).allSatisfy(trade -> {
            assertThat(trade.getExchangeName()).isEqualTo("BSE");
            assertThat(trade.getAssetType()).isEqualTo(AssetType.MUTUAL_FUND);
        });
        assertMoney(167.227 + 85.825, lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum());
    }

    @Test
    void importTrades_whenALayoutAFundCellIsNotWhatItWrites_refusesTheFile() {
        // Given
        setStart(START, "UPSTOX").statusCode(200);
        Map<String, Consumer<Object[]>> mistakes = new HashMap<>();
        mistakes.put("Multiply", row -> row[12] = 2.0);
        mistakes.put("Strike Price", row -> row[13] = 5.0);
        mistakes.put("Trade Num", row -> row[7] = "123");
        mistakes.put("Exchange", row -> row[3] = "NSE");
        mistakes.put("Segment", row -> row[4] = "EQ");

        mistakes.forEach((column, mistake) -> {
            Object[] row = fundRowA(45800, 167.227, 11.9593, 1999.9179);
            mistake.accept(row);

            // When / Then
            importFile(upstoxWorkbook(FUND_HEADER_A, List.<Object[]>of(row)), "UPSTOX").statusCode(400)
                    .body("detail", containsString("Row 11, " + column + ":"));
        });
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAnUpstoxStatementListsOldestFirst_refusesIt() {
        // Given — every Upstox sample lists the newest trade first
        setStart(START, "UPSTOX").statusCode(200);
        byte[] file = upstoxFunds(fundRowB(45779, "Buy", 4.67, 107.16, 500.03), fundRowB(45790, "Buy", 4.72, 105.86, 500.00));

        // When / Then
        importFile(file, "UPSTOX").statusCode(400).body("detail", containsString("Row 13")).body("detail", containsString("newest"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAFundIsBoughtAndSoldOnOneDay_recordsThemInTheFilesOrderForThatDay() {
        // Given — no time is written, so a day's order is the file's: newest day first, within a day the earliest first, as the
        // 2022-23 sample's one day with two trades shows; here the buy above the sale on one day, below a later buy
        setStart(START, "UPSTOX").statusCode(200);
        byte[] file = upstoxFunds(fundRowB(45800, "Buy", 1.00, 106.00, 106.00), fundRowB(45790, "Buy", 4.72, 105.86, 500.00),
                fundRowB(45790, "Sell", 2.00, 105.86, 211.72));

        // When / Then — 4.72 - 2.00 + 1.00 held
        importFile(file, "UPSTOX").statusCode(200).body(containsString("3 recorded"));
        assertMoney(3.72, lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum());
    }

    @Test
    void importTrades_whenAnUpstoxStatementEndsWithAnUnknownNote_refusesIt() {
        // Given — only the transition notice the owner's 2025-26 statement carries is passed over
        setStart(START, "UPSTOX").statusCode(200);
        List<Object[]> rows = new ArrayList<>(List.<Object[]>of(fundRowB(45779, "Buy", 4.67, 107.16, 500.03)));
        rows.add(new Object[] {"Some other note"});

        // When / Then
        importFile(upstoxWorkbook(FUND_HEADER_B, rows), "UPSTOX").statusCode(400).body("detail", containsString("Row 13"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAnUpstoxScripCodeIsNotRegistered_holdsTheRowNamingIt() {
        // Given
        setStart(START, "UPSTOX").statusCode(200);
        Object[] row = upstoxRow(45779, "Buy", 10, 100.5, "10000001", "09:30:15");
        row[5] = "999999";

        // When / Then — held until its alias is registered, not a refused file (W-596, D-1433 C1)
        importFile(upstox(row), "UPSTOX").statusCode(200).body(containsString("1 held"));
        assertThat(pendingTradeRepository.findAll()).singleElement().extracting(PendingTradeEntity::getReasonCode, PendingTradeEntity::getReason)
                .containsExactly(PendingReasonCode.UNKNOWN_INSTRUMENT, "SCRIP_CODE \"999999\" is not registered; register it at /api/v1/admin/portfolio/instrument-aliases");
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenEveryRowPasses_recordsEachThroughV2() {
        // Given
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-05-02", "buy", 10, 100.5, "T1", "O1"), equity("2025-05-02", "buy", 5, 101, "T2", "O2"),
                equity("2025-06-10", "sell", 12, 120, "T3", "O3"));

        // When
        importFile(file, "ZERODHA").statusCode(200).body(containsString("3 recorded, 0 already recorded"));

        // Then — FIFO: the 10 sold whole, 2 of the 5, so 3 held
        assertThat(transactionsOf(USER)).hasSize(3);
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(3.0);
        assertThat(transactionsOf(USER)).allSatisfy(trade -> {
            assertThat(trade.getStockCode()).isEqualTo("ACME");
            assertThat(trade.getBrokerName()).isEqualTo(BrokerName.ZERODHA);
            assertThat(trade.getAccountHolderId()).isEqualTo(holderId(USER, HOLDER));
        });
    }

    @Test
    void importTrades_whenARowHasAnExecutionTime_recordsItInUtc() {
        // Given — Zerodha writes each row's time in IST, UTC + 5:30
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-05-02", "buy", 10, 100.5, "T1", "O1"), equity("2025-06-10", "sell", 4, 120, "T2", "O2"));

        // When
        importFile(file, "ZERODHA").statusCode(200).body(containsString("2 recorded"));

        // Then — 10:15:30 − 5:30 = 04:45:30 UTC (W-466)
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getOrderExecutionTime).containsExactlyInAnyOrder(
                LocalDateTime.parse("2025-05-02T04:45:30"), LocalDateTime.parse("2025-06-10T04:45:30"));
    }

    @Test
    void importTrades_whenTheFileListsTheSaleFirst_recordsInExecutionOrder() {
        // Given — newest first; the sale would find no lot if recorded in file order
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-06-10", "sell", 4, 120, "T2", "O2"), equity("2025-05-02", "buy", 10, 100, "T1", "O1"));

        // When / Then
        importFile(file, "ZERODHA").statusCode(200).body(containsString("2 recorded"));
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(6.0);
    }

    @Test
    void importTrades_whenTheSameFileIsSentAgain_recordsNothingTwice() {
        // Given
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-05-02", "buy", 10, 100.5, "T1", "O1"), equity("2025-05-03", "buy", 5, 101, "T2", "O2"));
        importFile(file, "ZERODHA").statusCode(200);

        // When / Then
        importFile(file, "ZERODHA").statusCode(200).body(containsString("0 recorded, 2 already recorded"));
        assertThat(transactionsOf(USER)).hasSize(2);
    }

    @Test
    void importTrades_whenTheHolderWasRenamedSince_recordsNothingTwice() {
        // Given — W-506: an imported row's key named its holder by the register's name, so a rename made the same file new
        setStart(START).statusCode(200);
        String holder = holderId(USER, HOLDER);
        byte[] file = tradebook(equity("2025-05-02", "buy", 10, 100.5, "T1", "O1"), equity("2025-05-03", "buy", 5, 101, "T2", "O2"));
        importFileFor(file, holder).statusCode(200);
        accountHolders.rename(USER, holder, "Holder Renamed");

        // When / Then
        importFileFor(file, holder).statusCode(200).body(containsString("0 recorded, 2 already recorded"));
        assertThat(transactionsOf(USER)).hasSize(2);
    }

    @Test
    void importTrades_whenItsRowsWereRecordedBeforeW505b_recognisesThemUnderTheirEarlierKeys() throws NoSuchAlgorithmException {
        // Given — two rows recorded before W-505b, the first imported as SELF, the second as OUTSOURCED: their stored keys carry
        // the type and the holder's name, written here from the earlier key's fields (TradeFingerprint.ofRow before W-505b)
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-05-02", "buy", 10, 100.5, "T1", "O1"), equity("2025-05-03", "buy", 5, 101, "T2", "O2"));
        importFile(file, "ZERODHA").statusCode(200);
        for (TransactionEntity stored : transactionsOf(USER)) {
            String type = "O1".equals(stored.getOrderId()) ? "SELF" : "OUTSOURCED";
            stored.setIdempotencyKey("broker-trade:" + keyBeforeW505b(stored, type) + ":1");
            saveTransaction(stored);
        }

        // When / Then
        importFile(file, "ZERODHA").statusCode(200).body(containsString("0 recorded, 2 already recorded"));
        assertThat(transactionsOf(USER)).hasSize(2);
    }

    @Test
    void importTrades_whenTwoRowsAreEqual_recordsBothAndASecondSendNeither() {
        // Given — two fills of one order at one price and time, as the owner's Fyers file shows; equal in every field V2 keeps
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-05-02", "buy", 1, 634, "T1", "O1"), equity("2025-05-02", "buy", 1, 634, "T2", "O1"));

        // When / Then
        importFile(file, "ZERODHA").statusCode(200).body(containsString("2 recorded, 0 already recorded"));
        importFile(file, "ZERODHA").statusCode(200).body(containsString("0 recorded, 2 already recorded"));
        assertThat(transactionsOf(USER)).hasSize(2);
    }

    @Test
    void importTrades_whenAFundIsBoughtAndPartSold_keepsTheFractionalUnits() {
        // Given
        setStart(START).statusCode(200);
        byte[] file = tradebook(fund("2025-05-02", "buy", 7.875, 126.97, "M1"), fund("2025-06-02", "sell", 3.68, 135.88, "M2"));

        // When
        importFile(file, "ZERODHA").statusCode(200).body(containsString("2 recorded"));

        // Then — 7.875 - 3.68, by hand
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> {
            assertThat(lot.getAssetType()).isEqualTo(AssetType.MUTUAL_FUND);
            assertThat(lot.getQuantity()).isEqualTo(4.195, Offset.offset(1e-9));
        });
    }

    @Test
    void importTrades_whenAZerodhaFileIsNotAWorkbook_refusesItSayingSo() {
        // Given — a CSV sent as a Zerodha tradebook; POI's NotOfficeXmlFileException is not a BadRequestException (W-451)
        byte[] csv = "Symbol,ISIN".getBytes(StandardCharsets.UTF_8);

        // When / Then
        importFile(csv, "ZERODHA").statusCode(400).body("detail", containsString("not an .xlsx workbook"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAZerodhaRowNamesItsIsin_storesItOnTheTradeAndTheLot() {
        // Given
        setStart(START).statusCode(200);

        // When
        importFile(tradebook(equity("2025-05-02", "buy", 10, 100, "T1", "O1")), "ZERODHA").statusCode(200);

        // Then — W-522: the row's own ISIN, which the registry holds for ACME
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getIsin).containsExactly(ACME_ISIN);
        assertThat(lotsOf(USER)).extracting(AssetEntity::getIsin).containsExactly(ACME_ISIN);
    }

    @Test
    void importTrades_whenNoStartIsSet_refusesTheFile() {
        // When / Then
        importFile(tradebook(equity("2025-05-02", "buy", 10, 100, "T1", "O1")), "ZERODHA").statusCode(400)
                .body("detail", containsString("start"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenARowIsBeforeTheStart_refusesTheFileNamingTheDate() {
        // Given
        setStart(START).statusCode(200);

        // When / Then
        importFile(tradebook(equity("2025-05-02", "buy", 10, 100, "T1", "O1"), equity("2025-03-31", "buy", 1, 100, "T2", "O2")),
                "ZERODHA").statusCode(400).body("detail", containsString("2025-04-01")).body("detail", containsString("Row 17"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void setStart_whenSetAgain_keepsTheSameDateAndRefusesAnother() {
        // When / Then
        setStart(START).statusCode(200);
        setStart(START).statusCode(200);
        setStart(START.plusDays(1)).statusCode(400).body("detail", containsString("2025-04-01"));
    }

    @Test
    void importTrades_whenAnIsinIsNotRegistered_recordsTheRestAndHoldsThatRowNamingIt() {
        // Given
        setStart(START).statusCode(200);
        String[] row = equity("2025-05-02", "buy", 10, 100, "T1", "O1");
        row[1] = "INE999Z01019";

        // When / Then — the registered row records, the other is held (W-596, D-1433 C1)
        importFile(tradebook(equity("2025-05-02", "buy", 1, 100, "T0", "O0"), row), "ZERODHA").statusCode(200)
                .body(containsString("1 recorded")).body(containsString("1 held"));
        assertThat(pendingTradeRepository.findAll()).singleElement().satisfies(held -> {
            assertThat(held.getReasonCode()).isEqualTo(PendingReasonCode.UNKNOWN_INSTRUMENT);
            assertThat(held.getReason()).contains("INE999Z01019");
        });
        assertThat(transactionsOf(USER)).hasSize(1);
    }

    @Test
    void importTrades_whenACellIsNotWhatTheLayoutWrites_refusesTheFileNamingRowColumnAndValue() {
        // Given
        setStart(START).statusCode(200);
        Map<String, Consumer<String[]>> mistakes = new HashMap<>();
        mistakes.put("Trade Type", row -> row[6] = "BUY");
        mistakes.put("Exchange", row -> row[3] = "BMF");
        mistakes.put("Series", row -> row[5] = "BE");
        mistakes.put("Segment", row -> row[4] = "FO");
        mistakes.put("Trade Date", row -> row[2] = "02-05-2025");
        mistakes.put("Order Execution Time", row -> row[12] = "2025-05-03T10:00:00");
        mistakes.put("Quantity", row -> row[8] = "2.5");
        mistakes.put("Price", row -> row[9] = "0");
        mistakes.put("Trade ID", row -> row[10] = "");
        mistakes.put("Symbol", row -> row[0] = "");

        mistakes.forEach((column, mistake) -> {
            String[] row = equity("2025-05-02", "buy", 10, 100, "T1", "O1");
            mistake.accept(row);

            // When / Then
            importFile(tradebook(row), "ZERODHA").statusCode(400).body("detail", containsString("Row 16, " + column + ":"));
        });
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenARowIsAnAuctionTrade_refusesIt() {
        // Given
        setStart(START).statusCode(200);
        String[] row = equity("2025-05-02", "buy", 10, 100, "T1", "O1");
        row[7] = "true";

        // When / Then
        importFile(tradebook(row), "ZERODHA").statusCode(400).body("detail", containsString("Auction"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenTheHeaderIsNotZerodhas_refusesTheFile() {
        // Given
        setStart(START).statusCode(200);
        String[] renamed = HEADER.clone();
        renamed[10] = "Trade Number";

        // When / Then
        importFile(workbook(renamed, List.<String[]>of(equity("2025-05-02", "buy", 10, 100, "T1", "O1"))), "ZERODHA").statusCode(400)
                .body("detail", containsString("header"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAFyersFileSellsWhatIsHeld_recordsEachSaleOnTheNamedExchange() {
        // Given — 10 + 5 ACME held at Fyers; the file (newest first) sells 1 twice in one order, the two rows identical, then 4
        setStart(START, "FYERS").statusCode(200);
        buyThroughV2("FYERS", 10, "2025-04-10");
        buyThroughV2("FYERS", 5, "2025-04-11");
        byte[] file = fyers(fyersRow("08 Dec 2025, 10:40:32 AM", "1.00", "634.00", "634.00", "1111111111111111", "22222222222222"),
                fyersRow("08 Dec 2025, 10:40:32 AM", "1.00", "634.00", "634.00", "1111111111111111", "22222222222222"),
                fyersRow("02 May 2025, 12:38:01 PM", "4.00", "1,234.50", "4,938.00", "3333333333333333", "44444444444444"));

        // When
        importFile(file, "FYERS", "NSE").statusCode(200).body(containsString("3 recorded, 0 already recorded"));

        // Then — 15 - 4 - 1 - 1 held; every sale on NSE, as the request named it (C7b), under the registered code
        assertThat(transactionsOf(USER).stream().filter(trade -> trade.getTransactionType() == TransactionType.SELL).toList())
                .hasSize(3).allSatisfy(sale -> {
                    assertThat(sale.getExchangeName()).isEqualTo("NSE");
                    assertThat(sale.getStockCode()).isEqualTo("ACME");
                });
        assertMoney(9.0, lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum());
        importFile(file, "FYERS", "NSE").statusCode(200).body(containsString("0 recorded, 3 already recorded"));
    }

    @Test
    void importTrades_whenAFyersFileBuysThenSells_recordsBothThroughV2() {
        // Given — newest first: a sale of 4 on 2 May after a buy of 10 on 20 Apr, both in the sale's form, side BUY (D-1185)
        setStart(START, "FYERS").statusCode(200);
        String[] buy = fyersRow("20 Apr 2025, 10:15:00 AM", "10.00", "100.00", "1,000.00", "5555555555555555", "66666666666666");
        buy[3] = "BUY";
        byte[] file = fyers(fyersRow("02 May 2025, 12:38:01 PM", "4.00", "120.00", "480.00", "3333333333333333", "44444444444444"), buy);

        // When
        importFile(file, "FYERS", "NSE").statusCode(200).body(containsString("2 recorded, 0 already recorded"));

        // Then — 10 bought, 4 sold: 6 held
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getTransactionType)
                .containsExactlyInAnyOrder(TransactionType.BUY, TransactionType.SELL);
        assertMoney(6.0, lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum());
        importFile(file, "FYERS", "NSE").statusCode(200).body(containsString("0 recorded, 2 already recorded"));
    }

    @Test
    void importTrades_whenTheExchangeIsMissingForFyersOrNamedForAnotherBroker_refusesIt() {
        // Given
        setStart(START, "FYERS").statusCode(200);
        setStart(START).statusCode(200);
        byte[] fyersFile = fyers(fyersRow("02 May 2025, 12:38:01 PM", "4.00", "100.00", "400.00", "3333333333333333", "44444444444444"));

        // When / Then
        importFile(fyersFile, "FYERS").statusCode(400).body("detail", containsString("exchange"));
        importFile(fyersFile, "FYERS", "BMF").statusCode(400).body("detail", containsString("BMF"));
        importFile(tradebook(equity("2025-05-02", "buy", 10, 100, "T1", "O1")), "ZERODHA", "NSE").statusCode(400)
                .body("detail", containsString("exchange"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAFyersCellIsNotWhatTheFileWrites_refusesTheFileNamingRowColumnAndValue() {
        // Given
        setStart(START, "FYERS").statusCode(200);
        buyThroughV2("FYERS", 10, "2025-04-10");
        Map<String, Consumer<String[]>> mistakes = new HashMap<>();
        mistakes.put("Side", row -> row[3] = "Buy");
        mistakes.put("Product type", row -> row[4] = "Margin");
        mistakes.put("Segment", row -> row[8] = "F&O");
        mistakes.put("Qty", row -> {
            row[5] = "1.50";
            row[7] = "150.00";
        });
        mistakes.put("Traded price", row -> {
            row[6] = "1,00,000.00";
            row[7] = "4,00,000.00";
        });
        mistakes.put("Total value", row -> row[7] = "401.00");
        mistakes.put("Date & time", row -> row[2] = "2025-05-02 12:38:01");
        mistakes.put("Exchange order ID", row -> row[9] = "3333333333333333");
        mistakes.put("Symbol code", row -> row[1] = "");

        mistakes.forEach((column, mistake) -> {
            String[] row = fyersRow("02 May 2025, 12:38:01 PM", "4.00", "100.00", "400.00", "3333333333333333", "44444444444444");
            mistake.accept(row);

            // When / Then — the header is line 8, so the first trade is row 9
            importFile(fyers(row), "FYERS", "NSE").statusCode(400).body("detail", containsString("Row 9, " + column + ":"));
        });
        assertThat(transactionsOf(USER).stream().filter(trade -> trade.getTransactionType() == TransactionType.SELL)).isEmpty();
    }

    @Test
    void importTrades_whenAFyersSymbolIsUnknown_holdsItAndAnUnknownHeaderRefusesTheFile() {
        // Given
        setStart(START, "FYERS").statusCode(200);
        String[] row = fyersRow("02 May 2025, 12:38:01 PM", "4.00", "100.00", "400.00", "3333333333333333", "44444444444444");
        row[0] = "OTHER LTD";
        row[1] = "OTHER LTD";

        // When / Then — an unknown symbol is held (W-596, D-1433 C1); an unknown header still refuses the file
        importFile(fyers(row), "FYERS", "NSE").statusCode(200).body(containsString("1 held"));
        assertThat(pendingTradeRepository.findAll()).singleElement().extracting(PendingTradeEntity::getReason).isEqualTo(
                "BROKER_SYMBOL \"OTHER LTD\" is not registered; register it at /api/v1/admin/portfolio/instrument-aliases");
        importFile(fyersFile(FYERS_HEADER.replace("Qty", "Quantity"), List.of()), "FYERS", "NSE").statusCode(400)
                .body("detail", containsString("header"));
    }

    @Test
    void importTrades_whenARowIsBeforeAnActionAlreadyPerformed_rebuildsItsHoldingToTakeIt() {
        // Given — a 2:1 split recorded on 2025-07-01, already performed for this user's Zerodha ACME
        setStart(START).statusCode(200);
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("ACME");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2025, 7, 1));
        split.setExDate(LocalDate.of(2025, 7, 1));
        split.setRatio("2:1");
        corporateActionRepository.save(split);
        saveAppliedAction(USER, split, BrokerName.ZERODHA);

        // When — a buy of 10 at ₹100 before it, refused before W-540d3c
        importFile(tradebook(equity("2025-06-02", "buy", 10, 100, "T1", "O1")), "ZERODHA").statusCode(200)
                .body(containsString("1 recorded"));

        // Then — the holding is rebuilt to take the split: 10 × 2 = 20 at ₹100 ÷ 2 = ₹50
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualTo(20.0);
            assertMoney(50.0, lot.getPrice());
        });
    }

    @Test
    void importTrades_whenARowIsAfterAnActionNotYetPerformed_appliesItFirstAndRecordsTheRow() {
        // Given — a 2:1 split of ACME recorded on 2025-07-01, not performed for this user
        setStart(START).statusCode(200);
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("ACME");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2025, 7, 1));
        split.setExDate(LocalDate.of(2025, 7, 1));
        split.setRatio("2:1");
        corporateActionRepository.save(split);

        // When — a buy before the split, then one after it
        importFile(tradebook(equity("2025-06-02", "buy", 10, 100, "T1", "O1"), equity("2025-07-02", "buy", 5, 50, "T2", "O2")),
                "ZERODHA").statusCode(200)
                // Then — both recorded, nothing held back (W-540d3c): the split is applied before the second row
                .body(containsString("2 recorded, 0 already recorded")).body(not(containsString("held back")));
        assertThat(transactionsOf(USER)).hasSize(2);
        assertThat(pendingTradeRepository.findAll().stream().filter(row -> USER.equals(row.getEmail())).toList()).isEmpty();
        // 10 × 2 = 20 from the first buy, then the 5 bought after the split: 25
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(25.0);
    }

    @Test
    void importTrades_whenASaleHasNoLot_holdsTheSaleAndLaterRowsWhileOtherStocksRecord() {
        // Given — ACME has no lot at the sale. The equal buy later that day must wait, while OTHER's buy can record.
        setStart(START).statusCode(200);
        registerIsins("OTHER");
        String[] other = equity("2025-05-03", "buy", 5, 110, "T3", "O3");
        other[0] = "OTHER";
        other[1] = isinFor("OTHER");
        String[] later = equity("2025-05-02", "buy", 4, 150, "T2", "O2");
        later[12] = "2025-05-02T11:15:30";
        byte[] file = tradebook(equity("2025-05-02", "sell", 4, 150, "T1", "O1"), later, other);

        // When
        importFile(file, "ZERODHA").statusCode(200).body(containsString("1 recorded, 0 already recorded")).body(containsString("2 held for your answer"));

        // Then
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getStockCode).containsExactly("OTHER");
        assertThat(pendingTradeRepository.findAll()).satisfiesExactlyInAnyOrder(row -> {
            assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.EXCEEDS_HOLDING);
            assertThat(row.getReason()).isEqualTo("0 held on 2025-05-02, 4 sold");
            assertThat(row.getQuantity()).isEqualTo(4.0);
        }, row -> assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.WAITING_BEHIND));
        importFile(file, "ZERODHA").statusCode(200).body(containsString("0 recorded, 3 already recorded"));
        assertThat(pendingTradeRepository.findAll()).hasSize(2);
    }

    @Test
    void importTrades_whenOnlyPartOfASaleIsCovered_holdsTheWholeSale() {
        // Given — 100 shares on 1 May and 50 on 3 May; only the first 100 are available on the sale date
        setStart(START).statusCode(200);
        importFile(tradebook(equity("2025-05-01", "buy", 100, 100, "T1", "O1"),
                equity("2025-05-03", "buy", 50, 110, "T2", "O2")), "ZERODHA").statusCode(200);

        // When
        importFile(tradebook(equity("2025-05-02", "sell", 120, 150, "T3", "O3")), "ZERODHA").statusCode(200)
                .body(containsString("0 recorded, 0 already recorded")).body(containsString("1 held for your answer"));

        // Then — no portion of the sale changes the 100 and 50 share lots
        assertThat(pendingTradeRepository.findAll()).singleElement().satisfies(row -> {
            assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.EXCEEDS_HOLDING);
            assertThat(row.getReason()).isEqualTo("100 held on 2025-05-02, 120 sold");
            assertThat(row.getQuantity()).isEqualTo(120.0);
        });
        assertThat(lotsOf(USER)).extracting(AssetEntity::getQuantity).containsExactlyInAnyOrder(100.0, 50.0);
        assertThat(tradeOutcomeRepository.findByEmail(USER)).isEmpty();
    }

    @Test
    void importTrades_whenARecordedLateBuyPrecedesAShortSale_rebuildsAndHoldsTheSale() {
        // Given — 10 @ ₹100, then 6 sold; late history will add an earlier buy of 5 @ ₹50.
        setStart(START).statusCode(200);
        importFile(tradebook(equity("2025-06-10", "buy", 10, 100, "T1", "O1"),
                equity("2025-06-20", "sell", 6, 200, "T2", "O2")), "ZERODHA").statusCode(200);

        // When
        importFile(tradebook(equity("2025-06-05", "buy", 5, 50, "T3", "O3"),
                equity("2025-06-25", "sell", 100, 110, "T4", "O4")), "ZERODHA").statusCode(200)
                .body(containsString("1 recorded, 0 already recorded")).body(containsString("1 held for your answer"));

        // Then — the old sale consumes the late 5 and 1 of the 10, so 9 @ ₹100 remain.
        assertThat(transactionsOf(USER)).hasSize(3);
        assertThat(pendingTradeRepository.findAll()).singleElement()
                .satisfies(row -> assertThat(row.getReason()).isEqualTo("9 held on 2025-06-25, 100 sold"));
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualTo(9.0);
            assertMoney(100.0, lot.getPrice());
        });
    }

    @Test
    void record_whenAnOpeningCoversAHeldSale_releasesItAndTheRowsBehindIt() {
        // Given — a sale of 4 before a later buy of 7; neither has recorded yet.
        setStart(START).statusCode(200);
        importFile(tradebook(equity("2025-05-02", "sell", 4, 150, "T1", "O1"),
                equity("2025-05-03", "buy", 7, 200, "T2", "O2")), "ZERODHA").statusCode(200)
                .body(containsString("2 held"));

        // When
        String openingId = recordOpening(10);

        // Then — 4 comes from the opening, with 6 opening shares and all 7 later shares left.
        assertThat(pendingTradeRepository.findAll()).extracting(PendingTradeEntity::getStatus)
                .containsExactly(PendingTradeStatus.RECORDED, PendingTradeStatus.RECORDED);
        assertThat(tradeOutcomeRepository.findByEmail(USER)).singleElement().satisfies(row -> {
            assertThat(row.getSourceBuyLotId()).isEqualTo(openingId);
            assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2025, 4, 1));
            assertThat(row.getSellQuantity()).isEqualTo(4.0);
        });
        assertThat(lotsOf(USER)).extracting(AssetEntity::getQuantity).containsExactlyInAnyOrder(6.0, 7.0);
    }

    private String recordOpening(int quantity) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.ofEntries(Map.entry("stockCode", "ACME"), Map.entry("isin", ACME_ISIN), Map.entry("brokerName", "ZERODHA"),
                        Map.entry("direction", "CREDIT"), Map.entry("reasonCode", "OPENING_POSITION"),
                        Map.entry("movementDate", "2025-05-01"), Map.entry("acquisitionDate", "2025-04-01"),
                        Map.entry("acquisitionDateBound", "EXACT"), Map.entry("acquisitionMode", "PURCHASE"),
                        Map.entry("quantity", quantity), Map.entry("unitCost", 100),
                        Map.entry("accountHolderId", holderId(USER, HOLDER))))
                .post("/api/v1/me/portfolio/movements").then().statusCode(201).extract().path("id");
    }

    @Test
    void importTrades_whenAZerodhaIpoRowIsImported_recordsACreditAtTheStatedDateAndLotsItAtItsPriceWithNoCharges() {
        // Given — a made-up IPO row with its credit date stated by the caller
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0));

        // When
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(200)
                .body(containsString("1 IPO credit recorded, 0 already recorded"));

        // Then — one IPO credit at the stated date, costs quantity × price, and no charges
        assertThat(securityMovementRepository.findByEmail(USER)).singleElement().satisfies(movement -> {
            assertThat(movement.getReasonCode()).isEqualTo(MovementReasonCode.IPO_CREDIT);
            assertThat(movement.getAccountHolderId()).isEqualTo(holderId(USER, HOLDER));
            assertThat(movement.getBrokerName()).isEqualTo(BrokerName.ZERODHA);
            assertThat(movement.getStockCode()).isEqualTo(IPO_A_SYMBOL);
            assertThat(movement.getIsin()).isEqualTo(IPO_A_ISIN);
            assertThat(movement.getQuantity()).isEqualTo(12.0);
            assertThat(movement.getMovementDate()).isEqualTo(LocalDate.of(2025, 5, 1));
            assertThat(movement.getUnitCost()).isEqualTo(250.0);
            assertThat(movement.getCharges()).isZero();
            assertThat(movement.getNotes()).contains("2025-05-02");
        });
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> {
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2025, 5, 1));
            assertThat(lot.getAvailableFrom()).isEqualTo(LocalDate.of(2025, 5, 1));
            assertThat(lot.getQuantity()).isEqualTo(12.0);
            assertThat(lot.getPrice()).isEqualTo(250.0);
            assertThat(lot.getBrokerCharges()).isZero();
            assertThat(lot.getMiscCharges()).isZero();
        });
        assertThat(transactionsOf(USER)).isEmpty();
        assertNoDifferences();

        // And a later sale of the credited shares is stamped IPO
        byte[] sale = tradebook(regularRow(IPO_A_SYMBOL, IPO_A_ISIN, "2025-05-05", "sell", 5, 300.0));
        importFile(sale, "ZERODHA").statusCode(200).body(containsString("1 recorded"));
        assertThat(tradeOutcomeRepository.findByEmail(USER)).singleElement()
                .extracting(TradeOutcomeEntity::getAcquisitionMode).isEqualTo(AcquisitionMode.IPO);
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(7.0));
        assertNoDifferences();
    }

    @Test
    void importTrades_whenOneFileHoldsTwoDifferentIposWithBothIdsIpo_recordsTwoCredits() {
        // Given — two symbols, both with blank ISIN and both ids "IPO"
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        registerIpoInstrument(IPO_B_SYMBOL, IPO_B_SYMBOL, IPO_B_ISIN);
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0),
                ipoRow(IPO_B_SYMBOL, "2025-05-03", 8, 310.0));

        // When
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01", IPO_B_SYMBOL + ":2025-05-02").statusCode(200)
                .body(containsString("2 IPO credits recorded, 0 already recorded"));

        // Then
        assertThat(securityMovementRepository.findByEmail(USER)).hasSize(2);
        assertThat(lotsOf(USER)).extracting(AssetEntity::getStockCode)
                .containsExactlyInAnyOrder(IPO_A_SYMBOL, IPO_B_SYMBOL);
        assertNoDifferences();
    }

    @Test
    void importTrades_whenTheSameIpoFileIsSentAgain_recordsNothingNew() {
        // Given — one IPO credit imported
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0));
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(200);

        // When / Then
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(200)
                .body(containsString("0 IPO credits recorded, 1 already recorded"));
        assertThat(securityMovementRepository.findByEmail(USER)).hasSize(1);
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(12.0));
        assertNoDifferences();
    }

    @Test
    void importTrades_whenTheIpoCreditWasEnteredByHandFirst_countsItAsAlreadyRecorded() {
        // Given — the same holder, broker, stock, quantity and unit cost entered by hand on another day
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        String manualId = recordManualIpoCredit(IPO_A_SYMBOL, IPO_A_ISIN, 12, "unitCost", 250.0, "2025-04-30");
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0));

        // When
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(200)
                .body(containsString("0 IPO credits recorded, 1 already recorded"));

        // Then
        assertThat(securityMovementRepository.findByEmail(USER)).singleElement()
                .extracting(SecurityMovementEntity::getId).isEqualTo(manualId);
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(12.0));
        assertNoDifferences();
    }

    @Test
    void importTrades_whenTheIpoCreditWasEnteredByItsTotalCost_countsItAsAlreadyRecorded() {
        // Given — 12 shares entered by hand at a total of 3,000, which is the file's 250 each
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        recordManualIpoCredit(IPO_A_SYMBOL, IPO_A_ISIN, 12, "totalCost", 3000.0, "2025-04-30");
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0));

        // When / Then
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(200)
                .body(containsString("0 IPO credits recorded, 1 already recorded"));
        assertThat(securityMovementRepository.findByEmail(USER)).hasSize(1);
        assertNoDifferences();
    }

    @Test
    void importTrades_whenAFileWithAnIpoRowAndAnEqualMarketBuyIsSentAgain_recordsNothingNew() {
        // Given — 12 shares allotted at 250 and 12 more bought on the exchange at 250: an imported trade, not one entered by hand
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0),
                regularRow(IPO_A_SYMBOL, IPO_A_ISIN, "2025-05-05", "buy", 12, 250.0));
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(200);

        // When / Then
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(200)
                .body(containsString("0 IPO credits recorded, 1 already recorded"))
                .body(containsString("0 recorded, 1 already recorded"));
        assertThat(securityMovementRepository.findByEmail(USER)).hasSize(1);
        assertThat(transactionsOf(USER)).hasSize(1);
        assertNoDifferences();
    }

    @Test
    void importTrades_whenTheHolderHasAnIpoCreditOfTheStockThatNoFileRowMatches_refusesNamingTheStoredRow() {
        // Given — a stored IPO credit of the same stock with another quantity and cost
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        String storedId = recordManualIpoCredit(IPO_A_SYMBOL, IPO_A_ISIN, 10, "unitCost", 200.0, "2025-04-30");
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0));

        // When
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(400)
                .body("detail", containsString(storedId)).body("detail", containsString(IPO_A_SYMBOL));

        // Then — nothing from the file was recorded
        assertThat(securityMovementRepository.findByEmail(USER)).hasSize(1);
        assertThat(transactionsOf(USER)).isEmpty();
        assertNoDifferences();
    }

    @Test
    void importTrades_whenTheHolderEnteredTheIpoByHandAsABuy_refusesNamingTheStoredTrade() {
        // Given — a hand-entered BUY of the same stock, quantity and price
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        Map<String, Object> buy = new HashMap<>();
        buy.put("stockCode", IPO_A_SYMBOL);
        buy.put("stockName", IPO_A_SYMBOL);
        buy.put("exchangeName", "NSE");
        buy.put("brokerName", "ZERODHA");
        buy.put("accountHolderId", holderId(USER, HOLDER));
        buy.put("assetType", "EQUITY");
        buy.put("transactionType", "BUY");
        buy.put("quantity", 12.0);
        buy.put("price", 250.0);
        buy.put("transactionDate", "2025-05-01");
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON).body(buy)
                .post("/api/v1/me/portfolio/transaction/v2").then().statusCode(200);
        String storedId = transactionsOf(USER).getFirst().getId();
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0));

        // When
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(400)
                .body("detail", containsString(storedId)).body("detail", containsString(IPO_A_SYMBOL));

        // Then — nothing from the file was recorded
        assertThat(securityMovementRepository.findByEmail(USER)).isEmpty();
        assertThat(transactionsOf(USER)).hasSize(1);
        assertNoDifferences();
    }

    @Test
    void importTrades_whenAnIpoRowHasNoCreditDateOrTheParameterMatchesNoRow_refusesBeforeRecording() {
        // Given
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0));

        // When / Then — no credit date
        importFileWithCredits(file).statusCode(400)
                .body("detail", containsString("Row 16"))
                .body("detail", containsString(IPO_A_SYMBOL))
                .body("detail", containsString("2025-05-02"))
                .body("detail", containsString("ipoCreditDate"));
        assertThat(securityMovementRepository.findByEmail(USER)).isEmpty();
        assertThat(transactionsOf(USER)).isEmpty();
        assertThat(lotsOf(USER)).isEmpty();

        // And a parameter naming no IPO row
        importFileWithCredits(file, "OTHER:2025-05-01").statusCode(400)
                .body("detail", containsString("OTHER"));
        assertThat(securityMovementRepository.findByEmail(USER)).isEmpty();
        assertThat(lotsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenOneFileHoldsAnIpoRowAndASaleOfThatStock_recordsTheCreditFirstAndBoth() {
        // Given — the sale is later than the credit date and the file lists the IPO row first
        setStart(START).statusCode(200);
        registerIpoInstrument(IPO_A_SYMBOL, IPO_A_SYMBOL, IPO_A_ISIN);
        byte[] file = tradebook(ipoRow(IPO_A_SYMBOL, "2025-05-02", 12, 250.0),
                regularRow(IPO_A_SYMBOL, IPO_A_ISIN, "2025-05-05", "sell", 5, 300.0));

        // When
        importFileWithCredits(file, IPO_A_SYMBOL + ":2025-05-01").statusCode(200)
                .body(containsString("1 IPO credit recorded, 0 already recorded"))
                .body(containsString("1 recorded, 0 already recorded"));

        // Then — the credit was recorded before the sale, which took 5 of the 12 credited shares
        assertThat(securityMovementRepository.findByEmail(USER)).hasSize(1);
        assertThat(transactionsOf(USER)).singleElement()
                .extracting(TransactionEntity::getTransactionType).isEqualTo(TransactionType.SELL);
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(7.0));
        assertThat(tradeOutcomeRepository.findByEmail(USER)).singleElement()
                .extracting(TradeOutcomeEntity::getAcquisitionMode).isEqualTo(AcquisitionMode.IPO);
        assertNoDifferences();
    }

    /** Sent through {@link HttpClient}: a RestAssured call other than POST throws inside its Groovy dispatch in this suite. */
    private Answer setStart(LocalDate startsOn) {
        return setStart(startsOn, "ZERODHA");
    }

    private Answer setStart(LocalDate startsOn, String broker) {
        String body = "{\"brokerName\":\"" + broker + "\",\"accountHolderId\":\"" + holderId(USER, HOLDER) + "\",\"startsOn\":\"" + startsOn + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + generateToken(USER)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        return send(request);
    }

    private static Answer send(HttpRequest request) {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return new Answer(client.send(request, HttpResponse.BodyHandlers.ofString()));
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

        Answer body(String path, Matcher<String> matcher) {
            MatcherAssert.assertThat(JsonPath.from(response.body()).getString(path), matcher);
            return this;
        }
    }

    private ValidatableResponse importFile(byte[] file, String broker) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "tradebook.xlsx", file)
                .multiPart("brokerName", broker).multiPart("accountHolderId", holderId(USER, HOLDER))
                .post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private ValidatableResponse importFile(byte[] file, String broker, String exchange) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "tradebook.csv", file)
                .multiPart("brokerName", broker).multiPart("accountHolderId", holderId(USER, HOLDER))
                .multiPart("exchangeName", exchange).post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    /** A buy through the V2 route, so a Fyers file of sales has lots to sell. */
    private void buyThroughV2(String broker, double quantity, String date) {
        Map<String, Object> trade = new HashMap<>();
        trade.put("stockCode", "ACME");
        trade.put("stockName", "Acme Ltd");
        trade.put("exchangeName", "NSE");
        trade.put("brokerName", broker);
        trade.put("accountHolderId", holderId(USER, HOLDER));
        trade.put("assetType", "EQUITY");
        trade.put("transactionType", "BUY");
        trade.put("quantity", quantity);
        trade.put("price", 100.0);
        trade.put("transactionDate", date);
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON).body(trade)
                .post("/api/v1/me/portfolio/transaction/v2").then().statusCode(200);
    }

    /** Fyers' cells: name, code, date and time, side, product, quantity, price, total, segment, exchange order id, OMS order id. */
    @Test
    void importTrades_whenAFyersRowHasTheDashProductAndALetterId_parsesIt() {
        // Given — a JIOFIN row: product "-", ids NDIR286 (W-540g)
        setStart(LocalDate.of(2023, 4, 1), "FYERS").statusCode(200);
        registerFyersSymbol("JIOFIN");
        byte[] file = fyers(fyersRow("JIOFIN", "16 Jan 2024, 12:00:00 AM", "BUY", "-", "2.00", "252.00", "504.00"));

        // When / Then — the row records
        importFile(file, "FYERS", "NSE").statusCode(200).body(containsString("1 recorded"));
        assertThat(portfolioRepository.findAll().stream().filter(lot -> "JIOFIN".equals(lot.getStockCode())))
                .singleElement().extracting(AssetEntity::getQuantity).isEqualTo(2.0);
    }

    @Test
    void importTrades_whenAFyersFileHoldsABuybackPairAndTheBuybackIsStored_pendsBothInOneGroup() {
        // Given — the BAJAJ buyback stored as runbook §1.51 enters it; a file with the pair (SELL then BUY, 19 Mar 2024)
        setStart(LocalDate.of(2023, 4, 1), "FYERS").statusCode(200);
        registerFyersSymbol("BAJAJ");
        storeBajajBuyback();
        byte[] file = fyers(
                fyersRow("BAJAJ", "19 Mar 2024, 12:00:00 AM", "SELL", "Delivery", "1.00", "10,000.00", "10,000.00"),
                fyersRow("BAJAJ", "19 Mar 2024, 12:00:00 AM", "BUY", "Delivery", "1.00", "10,000.00", "10,000.00"));

        // When
        importFile(file, "FYERS", "NSE").statusCode(200);

        // Then — the sale pends inside the window and the buy offsetting it, in one group
        List<PendingTradeEntity> pending = pendingTradeRepository.findAll().stream()
                .filter(row -> row.getStatus() == PendingTradeStatus.PENDING).toList();
        assertThat(pending).extracting(PendingTradeEntity::getReasonCode)
                .containsExactlyInAnyOrder(PendingReasonCode.INSIDE_TENDER_WINDOW, PendingReasonCode.OFFSETTING_PAIR);
        assertThat(pending).extracting(PendingTradeEntity::getGroupId).doesNotContainNull()
                .containsOnly(pending.getFirst().getGroupId());
    }

    @Test
    void importTrades_whenAFyersFileListsABuybackBuyBeforeItsSellAndTheBuybackIsStored_pendsBothInOneGroup() {
        // Given — the BAJAJ buyback stored; the file lists the 19 Mar BUY before the SELL, and the 21 Feb buy last
        setStart(LocalDate.of(2023, 4, 1), "FYERS").statusCode(200);
        registerFyersSymbol("BAJAJ");
        storeBajajBuyback();
        byte[] file = fyers(
                fyersRow("BAJAJ", "19 Mar 2024, 12:00:00 AM", "BUY", "Delivery", "1.00", "10,000.00", "10,000.00"),
                fyersRow("BAJAJ", "19 Mar 2024, 12:00:00 AM", "SELL", "Delivery", "1.00", "10,000.00", "10,000.00"),
                fyersRow("BAJAJ", "21 Feb 2024, 01:21:18 PM", "BUY", "Delivery", "1.00", "8,339.05", "8,339.05"));

        // When
        importFile(file, "FYERS", "NSE").statusCode(200).body(containsString("1 recorded")).body(containsString("2 held"));

        // Then — the sale pends inside the window and the buy offsetting it, in one group; only the 21 Feb lot is recorded
        List<PendingTradeEntity> pending = pendingTradeRepository.findAll().stream()
                .filter(row -> row.getStatus() == PendingTradeStatus.PENDING).toList();
        assertThat(pending).extracting(PendingTradeEntity::getReasonCode)
                .containsExactlyInAnyOrder(PendingReasonCode.INSIDE_TENDER_WINDOW, PendingReasonCode.OFFSETTING_PAIR);
        assertThat(pending).extracting(PendingTradeEntity::getGroupId).doesNotContainNull()
                .containsOnly(pending.getFirst().getGroupId());
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> {
            assertThat(lot.getStockCode()).isEqualTo("BAJAJ");
            assertThat(lot.getQuantity()).isEqualTo(1.0);
            assertMoney(8339.05, lot.getPrice());
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2024, 2, 21));
        });

        // When — the owner answers the group TENDER, accepted 1
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "TENDER", "acceptedQuantity", 1))
                .post("/api/v1/me/portfolio/pending-trades/groups/" + pending.getFirst().getGroupId() + "/resolution")
                .then().statusCode(200);

        // Then — both rows resolved, 0 held, one disposal on 20 Mar at ₹10,000 carrying BUYBACK, realised ₹1,660.95
        assertThat(pendingTradeRepository.findAll()).extracting(PendingTradeEntity::getStatus)
                .containsExactlyInAnyOrder(PendingTradeStatus.RECORDED, PendingTradeStatus.NOT_A_TRADE);
        assertThat(lotsOf(USER)).isEmpty();
        TradeOutcomeEntity row = tradeOutcomeRepository.findByEmail(USER).getFirst();
        assertThat(row.getStockCode()).isEqualTo("BAJAJ");
        assertMoney(10000, row.getSellPrice());
        assertThat(row.getSellDate()).isEqualTo(LocalDate.of(2024, 3, 20));
        assertThat(row.getDisposalCorporateAction()).isEqualTo(CorporateActionType.BUYBACK);
        assertMoney(1660.95, row.getNetProfit());
    }

    @Test
    void importTrades_whenAFyersFileHoldsABuybackPairAndNoBuybackIsStored_pendsWhatTheBuyOffsets() {
        // Given — the same pair, no buyback stored (the case §1.51 exists to prevent)
        setStart(LocalDate.of(2023, 4, 1), "FYERS").statusCode(200);
        registerFyersSymbol("BAJAJ");
        byte[] file = fyers(
                fyersRow("BAJAJ", "19 Mar 2024, 12:00:00 AM", "BUY", "Delivery", "1.00", "10,000.00", "10,000.00"),
                fyersRow("BAJAJ", "19 Mar 2024, 12:00:00 AM", "SELL", "Delivery", "1.00", "10,000.00", "10,000.00"));

        // When
        importFile(file, "FYERS", "NSE").statusCode(200);

        // Then — the buy records a lot and the sale offsetting it pends (T3); the window never applied
        assertThat(pendingTradeRepository.findAll().stream().filter(row -> row.getStatus() == PendingTradeStatus.PENDING))
                .extracting(PendingTradeEntity::getReasonCode).containsExactly(PendingReasonCode.OFFSETTING_PAIR);
        assertThat(portfolioRepository.findAll().stream().filter(lot -> "BAJAJ".equals(lot.getStockCode())))
                .singleElement().extracting(AssetEntity::getQuantity).isEqualTo(1.0);
    }

    private void registerFyersSymbol(String code) {
        Map<String, Object> symbol = alias(code, code);
        symbol.put("kind", "BROKER_SYMBOL");
        symbol.put("brokerName", "FYERS");
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(alias(isinFor(code), code), symbol)))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    private void storeBajajBuyback() {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("BAJAJ");
        action.setStockName("Bajaj Auto");
        action.setType(CorporateActionType.BUYBACK);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(LocalDate.of(2024, 2, 29));
        action.setWindowOpens(LocalDate.of(2024, 3, 6));
        action.setWindowCloses(LocalDate.of(2024, 3, 13));
        action.setWindowSettles(LocalDate.of(2024, 3, 20));
        action.setActionPrice("10000");
        action.setPriority(1);
        corporateActionRepository.save(action);

        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setCorporateActionId(action.getId());
        leg.setLegIndex(0);
        leg.setKind(CorporateActionLegKind.CASH_PER_UNIT);
        leg.setCashPerUnit(new BigDecimal("10000"));
        corporateActionLegRepository.save(leg);
    }

    private static String[] fyersRow(String symbolCode, String dateTime, String side, String product, String quantity,
                                     String price, String total) {
        return new String[] {symbolCode, symbolCode, dateTime, side, product, quantity, price, total, "Equity",
                "=\"" + symbolCode + "\"", "=\"" + symbolCode + "\""};
    }

    private static String[] fyersRow(String dateTime, String quantity, String price, String total, String exchangeOrder, String omsOrder) {
        return new String[] {"ACME LTD", "ACME LTD", dateTime, "SELL", "Delivery", quantity, price, total, "Equity",
            "=\"" + exchangeOrder + "\"", "=\"" + omsOrder + "\""};
    }

    static byte[] fyers(String[]... rows) {
        return fyersFile(FYERS_HEADER, Arrays.asList(rows));
    }

    /** Fyers' layout: six label lines (made up here), a blank line, the header on line 8, each cell quoted when it must be. */
    private static byte[] fyersFile(String header, List<String[]> rows) {
        StringBuilder file = new StringBuilder("Report Title,Tradebook report\nDate Range,From 01/04/2025 to 31/03/2026\n"
                + "Client Name,HOLDER ONE\nClient ID,XX00000\nPAN,AAAAA0000A\nDownload Timestamp,01/04/2026 10:00:00 IST\n\n");
        file.append(header).append('\n');
        for (String[] row : rows) {
            file.append(String.join(",", Arrays.stream(row).map(BrokerImportIntegrationTest::csvField).toList())).append('\n');
        }
        return file.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String csvField(String value) {
        return value.contains(",") || value.contains("\"") ? "\"" + value.replace("\"", "\"\"") + "\"" : value;
    }

    private static String[] equity(String date, String side, double quantity, double price, String tradeId, String orderId) {
        return new String[] {"ACME", ACME_ISIN, date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), tradeId, orderId, date + "T10:15:30"};
    }

    private static String[] fund(String date, String side, double quantity, double nav, String id) {
        return new String[] {"ACME FUND - DIRECT PLAN", FUND_ISIN, date, "BSE", "MF", "", side, "false", String.valueOf(quantity),
            String.valueOf(nav), id, id, date + "T00:00:00"};
    }

    private static byte[] tradebook(String[]... rows) {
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

    /** Upstox layout C's cells: day number, company, amount, exchange, segment, scrip code, type, trade number, time, side, quantity, price. */
    private static Object[] upstoxRow(double day, String side, double quantity, double price, String tradeNumber, String time) {
        return new Object[] {day, "Acme Ltd", quantity * price, "NSE", "EQ", ACME_SCRIP, "Equity", tradeNumber, time, side, quantity, price};
    }

    /** Layout B's cells: day, company, amount, exchange, segment, scrip code, type, strike, expiry, trade number, time, side, units, NAV. */
    private static Object[] fundRowB(double day, String side, double units, double nav, double amount) {
        return new Object[] {day, "Acme Fund Direct Growth", amount, "BMF", "MF", FUND_SCRIP, "MF", 0.0, "", "", "", side, units, nav};
    }

    /** Layout A's cells: as C's, then multiply, strike and expiry; trade number and time empty, as the sample writes them. */
    private static Object[] fundRowA(double day, double units, double nav, double amount) {
        return new Object[] {day, "ACME FUND GROWTH", amount, "BMF", "MF", FUND_SCRIP, "MF", "", "", "Buy", units, nav, 1.0, 0.0, ""};
    }

    /** Layout B with the notice the owner's 2025-26 statement ends with. */
    private static byte[] upstoxFunds(Object[]... rows) {
        List<Object[]> all = new ArrayList<>(Arrays.asList(rows));
        all.add(new Object[] {UPSTOX_NOTICE});
        return upstoxWorkbook(FUND_HEADER_B, all);
    }

    private static byte[] upstox(Object[]... rows) {
        return upstoxWorkbook(UPSTOX_HEADER, Arrays.asList(rows));
    }

    /** Upstox's layout: a title, a client block (rows 1 – 8), the header on row 10 from column A, a date cell styled dd-MM-yyyy. */
    private static byte[] upstoxWorkbook(String[] header, List<Object[]> rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("TRADE");
            sheet.createRow(0).createCell(0).setCellValue("TRADE STATEMENT");
            Row client = sheet.createRow(3);
            client.createCell(0).setCellValue("UCC");
            client.createCell(1).setCellValue("XXXXXX");
            Row head = sheet.createRow(header.length == FUND_HEADER_B.length ? 10 : 9);
            for (int column = 0; column < header.length; column++) {
                head.createCell(column).setCellValue(header[column]);
            }
            CellStyle dateStyle = book.createCellStyle();
            dateStyle.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("dd-MM-yyyy"));
            for (int index = 0; index < rows.size(); index++) {
                Row row = sheet.createRow(head.getRowNum() + 1 + index);
                Object[] cells = rows.get(index);
                for (int column = 0; column < cells.length; column++) {
                    Cell cell = row.createCell(column);
                    if (cells[column] instanceof Integer unstyled) {
                        cell.setCellValue(unstyled);
                    } else if (cells[column] instanceof Double number) {
                        cell.setCellValue(number);
                        if (column == 0) {
                            cell.setCellStyle(dateStyle);
                        }
                    } else {
                        cell.setCellValue((String) cells[column]);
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

    private ValidatableResponse importFileFor(byte[] file, String holderId) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "tradebook.xlsx", file)
                .multiPart("brokerName", "ZERODHA").multiPart("accountHolderId", holderId)
                .post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    /** The key an imported row was stored under before W-505b: its fields, the holder's name and the type, joined by U+001F. */
    private static String keyBeforeW505b(TransactionEntity row, String type) throws NoSuchAlgorithmException {
        String material = String.join("\u001f", USER, "ZERODHA", HOLDER, type, "EQUITY", "DELIVERY", "NSE", "ACME",
                row.getTransactionType().name(), row.getTransactionDate().toString(),
                BigDecimal.valueOf(row.getQuantity()).stripTrailingZeros().toPlainString(),
                BigDecimal.valueOf(row.getPrice()).stripTrailingZeros().toPlainString(), row.getOrderId());
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8)));
    }

    private void registerIpoInstrument(String symbol, String stockCode, String isin) {
        Map<String, Object> symbolAlias = alias(symbol, stockCode);
        symbolAlias.put("kind", "BROKER_SYMBOL");
        symbolAlias.put("brokerName", "ZERODHA");
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(alias(isin, stockCode), symbolAlias)))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    private ValidatableResponse importFileWithCredits(byte[] file, String... ipoCreditDates) {
        RequestSpecification request = given().header("Authorization", "Bearer " + generateToken(USER))
                .multiPart("file", "tradebook.xlsx", file).multiPart("brokerName", "ZERODHA")
                .multiPart("accountHolderId", holderId(USER, HOLDER));
        for (String creditDate : ipoCreditDates) {
            request.multiPart("ipoCreditDate", creditDate);
        }
        return request.post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private String recordManualIpoCredit(String stockCode, String isin, double quantity, String costField, double cost,
                                         String movementDate) {
        Map<String, Object> movement = new HashMap<>();
        movement.put("accountHolderId", holderId(USER, HOLDER));
        movement.put("brokerName", "ZERODHA");
        movement.put("assetType", "EQUITY");
        movement.put("stockCode", stockCode);
        movement.put("stockName", stockCode);
        movement.put("isin", isin);
        movement.put("direction", "CREDIT");
        movement.put("reasonCode", "IPO_CREDIT");
        movement.put("quantity", quantity);
        movement.put("movementDate", movementDate);
        movement.put(costField, cost);
        return given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(movement).post("/api/v1/me/portfolio/movements").then().statusCode(201)
                .extract().path("id");
    }

    private void assertNoDifferences() {
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + DIFFERENCES.replace("{email}", USER)))
                .header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).GET().build();
        HttpResponse<String> response = send(request).response();
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.from(response.body()).getList("content")).isEmpty();
    }

    private static String[] ipoRow(String symbol, String date, double quantity, double price) {
        String[] row = regularRow(symbol, "", date, "buy", quantity, price);
        row[10] = "IPO";
        row[11] = "IPO";
        return row;
    }

    private static String[] regularRow(String symbol, String isin, String date, String side, double quantity, double price) {
        return new String[] {symbol, isin, date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), "T-" + date + "-" + side, "O-" + date + "-" + side, date + "T10:15:30"};
    }

    private List<TransactionEntity> transactionsOf(String email) {
        return new ArrayList<>(transactionRepository.findAll().stream().filter(trade -> email.equals(trade.getEmail())).toList());
    }

    private List<AssetEntity> lotsOf(String email) {
        return portfolioRepository.findAll().stream().filter(lot -> email.equals(lot.getEmail()) && lot.getQuantity() > 0).toList();
    }
}
