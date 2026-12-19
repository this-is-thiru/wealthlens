package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import io.restassured.http.ContentType;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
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

/** W-591 (D-1434): POST /api/v1/me/portfolio/holdings/openings from a Zerodha holdings statement. */
class HoldingsOpeningIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "holdings-openings@example.com";
    private static final String ADMIN = "holdings-openings-admin@example.com";
    private static final String HOLDER = "Self";
    private static final String INFY_ISIN = "INE009A01021";

    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    @Autowired
    private BrokerImportStartRepository brokerImportStartRepository;

    /** The app's own clock and zone, so "today" is the day the service checks against. */
    @Autowired
    private Clock appClock;

    @BeforeEach
    void setUp() {
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", "ISIN");
        alias.put("value", INFY_ISIN);
        alias.put("stockCode", "INFY");
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(alias)))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    @Test
    void open_whenTodayZerodhaStatementPreviewedThenConfirmed_createsOpeningAndSetsImportStartToTomorrow() {
        // Given — W-591 hand figure: Zerodha statement dated today, INFY 10 @ avg ₹1,450.50 → total ₹14,505.00
        LocalDate today = LocalDate.now(appClock);
        LocalDate bound = today.minusYears(1);
        byte[] workbook = zerodhaHoldings(today, "INFY", INFY_ISIN, 10.0, 1450.50);

        // When / Then — confirm=false previews without writing
        given().header("Authorization", "Bearer " + generateToken(USER))
                .multiPart("file", "holdings.xlsx", workbook)
                .multiPart("brokerName", "ZERODHA")
                .multiPart("accountHolderId", holderId(USER, HOLDER))
                .multiPart("acquiredOnOrBefore", bound.toString())
                .multiPart("confirm", "false")
                .post("/api/v1/me/portfolio/holdings/openings")
                .then().statusCode(200)
                .body("confirmed", equalTo(false))
                .body("importStartsOn", equalTo(today.plusDays(1).toString()))
                .body("openings", hasSize(1))
                .body("openings[0].stockCode", equalTo("INFY"))
                .body("openings[0].totalCost", equalTo(14505.0f))
                .body("openings[0].movementId", nullValue());
        assertThat(securityMovementRepository.findByEmailAndStockCode(USER, "INFY")).isEmpty();
        assertThat(brokerImportStartRepository.findByEmailAndBrokerNameAndAccountHolderId(
                USER, BrokerName.ZERODHA, holderId(USER, HOLDER))).isEmpty();

        // When / Then — confirm=true writes the opening and sets import start to tomorrow
        given().header("Authorization", "Bearer " + generateToken(USER))
                .multiPart("file", "holdings.xlsx", workbook)
                .multiPart("brokerName", "ZERODHA")
                .multiPart("accountHolderId", holderId(USER, HOLDER))
                .multiPart("acquiredOnOrBefore", bound.toString())
                .multiPart("confirm", "true")
                .post("/api/v1/me/portfolio/holdings/openings")
                .then().statusCode(200)
                .body("confirmed", equalTo(true))
                .body("openings[0].movementId", notNullValue());

        assertThat(securityMovementRepository.findByEmailAndStockCode(USER, "INFY")).singleElement().satisfies(mov -> {
            assertThat(mov.getOpeningSource()).isEqualTo(OpeningSource.HOLDINGS_STATEMENT);
            assertThat(mov.getTotalCost()).isEqualTo(14505.0);
        });
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(
                USER, BrokerName.ZERODHA, holderId(USER, HOLDER))).singleElement().satisfies(lot ->
                assertThat(lot.getCostEvidence()).isEqualTo(CostEvidence.STATED_OPENING));
        assertThat(brokerImportStartRepository.findByEmailAndBrokerNameAndAccountHolderId(
                USER, BrokerName.ZERODHA, holderId(USER, HOLDER))).get().satisfies(start ->
                assertThat(start.getStartsOn()).isEqualTo(today.plusDays(1)));
    }

    @Test
    void open_whenStatementDatedYesterday_refusesNamingDate() {
        // Given — W-591 C2
        LocalDate yesterday = LocalDate.now(appClock).minusDays(1);
        byte[] workbook = zerodhaHoldings(yesterday, "INFY", INFY_ISIN, 10.0, 1450.50);

        // When / Then
        given().header("Authorization", "Bearer " + generateToken(USER))
                .multiPart("file", "holdings.xlsx", workbook)
                .multiPart("brokerName", "ZERODHA")
                .multiPart("accountHolderId", holderId(USER, HOLDER))
                .multiPart("acquiredOnOrBefore", yesterday.minusMonths(6).toString())
                .multiPart("confirm", "false")
                .post("/api/v1/me/portfolio/holdings/openings")
                .then().statusCode(400)
                .body("detail", containsString(yesterday.toString()));
    }

    /** Zerodha Console's layout, as {@code ZerodhaHoldingsTest} builds it: three sheets, the title on row 11, the header on row 23. */
    private static byte[] zerodhaHoldings(LocalDate statementDate, String symbol, String isin, double quantity, double average) {
        Object[] share = {symbol, isin, "IT", quantity, 0.0, quantity, 0.0, 0.0, average, average, 0.0, 0.0};
        List<Object> combinedShare = new ArrayList<>(List.of(share));
        combinedShare.add(3, "-");
        // The parser needs a holding on every sheet; this fund's ISIN is not registered, so it is listed and skipped.
        Object[] fund = {"ACME FLEXI CAP FUND - DIRECT PLAN", "INF000A01AB1", "Equity - Flexi Cap", 147.166, 0.0, 0.0, 0.0, 10.1921,
            10.276, 12.345, 0.823};
        List<Object> combinedFund = new ArrayList<>(List.of(fund));
        combinedFund.add(2, "-");
        combinedFund.add(6, "-");
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            sheet(book, "Equity", statementDate, List.of("Symbol", "ISIN", "Sector", "Quantity Available", "Quantity Discrepant",
                    "Quantity Long Term", "Quantity Pledged (Margin)", "Quantity Pledged (Loan)", "Average Price",
                    "Previous Closing Price", "Unrealized P&L", "Unrealized P&L Pct."), List.<Object[]>of(share));
            sheet(book, "Mutual Funds", statementDate, List.of("Symbol", "ISIN", "Instrument Type", "Quantity Available",
                    "Quantity Discrepant", "Quantity Pledged (Margin)", "Quantity Pledged (Loan)", "Average Price",
                    "Previous Closing Price", "Unrealized P&L", "Unrealized P&L Pct."), List.<Object[]>of(fund));
            sheet(book, "Combined", statementDate, List.of("Symbol", "ISIN", "Sector", "Instrument Type", "Quantity Available",
                    "Quantity Discrepant", "Quantity Long Term", "Quantity Pledged (Margin)", "Quantity Pledged (Loan)",
                    "Average Price", "Previous Closing Price", "Unrealized P&L", "Unrealize P&L Pct."),
                    List.of(combinedShare.toArray(), combinedFund.toArray()));
            book.write(out);
            return out.toByteArray();
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static void sheet(Workbook book, String name, LocalDate date, List<String> header, List<Object[]> rows) {
        Sheet sheet = book.createSheet(name);
        sheet.createRow(10).createCell(1).setCellValue(name + " Holdings Statement as on " + date);
        Row headerRow = sheet.createRow(22);
        for (int column = 0; column < header.size(); column++) {
            headerRow.createCell(column + 1).setCellValue(header.get(column));
        }
        for (int index = 0; index < rows.size(); index++) {
            Row row = sheet.createRow(23 + index);
            Object[] values = rows.get(index);
            for (int column = 0; column < values.length; column++) {
                if (values[column] instanceof Double number) {
                    row.createCell(column + 1).setCellValue(number);
                } else {
                    row.createCell(column + 1).setCellValue((String) values[column]);
                }
            }
        }
    }
}
