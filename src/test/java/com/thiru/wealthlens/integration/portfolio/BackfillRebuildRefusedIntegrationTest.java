package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.integration.portfolio.OpeningBackfillIntegrationTest.tradebook;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * W-586e e4 C2 & C3 (D-1460): on {@code BROKER_IMPORT}, a late key whose rebuild is refused ({@code REFUSED_V1_FLOW} or
 * {@code REFUSED_NOT_REPLAYED}) rolls back the family and re-runs holding the earliest late row as {@code REBUILD_REFUSED},
 * with later rows held {@code WAITING_BEHIND}. Release-all leaves it alone; {@code RECORD} lets it stand through
 * {@code HELD_RELEASE}; a template upload still lets it stand.
 */
class BackfillRebuildRefusedIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "rebuild-refused@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);
    private static final String IMPORTS = "/api/v1/me/portfolio/transactions/broker-imports";
    private static final String PENDING = "/api/v1/me/portfolio/pending-trades";
    private static final String UPLOADS = "/api/v1/me/portfolio/transactions/uploads?quarter=Q1";
    private static final String HOLDER_NAME = "Holder";

    @Autowired
    private BrokerImportStartService starts;

    @Autowired
    private PendingTradeRepository pendingTradeRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private String holder;

    @BeforeEach
    void setUp() {
        registerIsins("INFY", "TCS");
        holder = holderId(EMAIL, HOLDER_NAME);
        starts.setStart(USER, new BrokerImportStartRequest(BrokerName.ZERODHA, holder, LocalDate.of(2020, 1, 1)));
    }

    @Test
    void importTrades_whenLateRebuildIsRefusedV1Flow_holdsEarliestRowAndOtherStockRecords() {
        // Given: INFY holds a V1-flow trade dated 2021-01-15
        String v1TradeId = recordV1Buy("INFY", 10, 1000, "2021-01-15");

        // When: broker import sends two 2020 INFY buys and a 2020 TCS buy
        byte[] csv = tradebook(
                csvRow("INFY", "2020-03-01", "buy", 5, 800, "t1"),
                csvRow("INFY", "2020-06-01", "buy", 3, 850, "t2"),
                csvRow("TCS", "2020-04-01", "buy", 2, 2000, "t3"));
        importZerodha(csv);

        // Then: INFY's earliest late row is held REBUILD_REFUSED naming the reason, and the second waits behind it
        List<PendingTradeEntity> infyPending = pendingTradeRepository.findAll().stream()
                .filter(row -> EMAIL.equals(row.getEmail()) && "INFY".equals(row.getStockCode()))
                .toList();
        assertThat(infyPending).hasSize(2);
        PendingTradeEntity first = infyPending.stream()
                .filter(row -> LocalDate.of(2020, 3, 1).equals(row.getTransactionDate())).findFirst().orElseThrow();
        PendingTradeEntity second = infyPending.stream()
                .filter(row -> LocalDate.of(2020, 6, 1).equals(row.getTransactionDate())).findFirst().orElseThrow();
        assertThat(first.getReasonCode()).isEqualTo(PendingReasonCode.REBUILD_REFUSED);
        assertThat(first.getReason()).contains("V1");
        assertThat(second.getReasonCode()).isEqualTo(PendingReasonCode.WAITING_BEHIND);

        // No 2020 INFY transaction was recorded and the 2021 lot is unchanged
        assertThat(jdbc.queryForList(
                "SELECT id FROM portfolio.transactions WHERE email = ? AND stock_code = 'INFY'", String.class, EMAIL))
                .containsExactly(v1TradeId);
        assertThat(jdbc.queryForObject(
                "SELECT SUM(quantity) FROM portfolio.assets WHERE email = ? AND stock_code = 'INFY'", Double.class, EMAIL))
                .isEqualTo(10.0);

        // TCS in the same file recorded
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM portfolio.transactions WHERE email = ? AND stock_code = 'TCS'", Integer.class, EMAIL))
                .isEqualTo(1);
    }

    @Test
    void resolve_whenRebuildRefusedRowResolvedAsRecord_recordsAsStandingWhileReleaseAllSkipsIt() {
        // Given: INFY holds a V1-flow trade dated 2021-01-15 and a broker import holds two 2020 buys
        recordV1Buy("INFY", 10, 1000, "2021-01-15");
        byte[] csv = tradebook(
                csvRow("INFY", "2020-03-01", "buy", 5, 800, "t1"),
                csvRow("INFY", "2020-06-01", "buy", 3, 850, "t2"));
        importZerodha(csv);

        PendingTradeEntity refused = pendingTradeRepository.findAll().stream()
                .filter(row -> EMAIL.equals(row.getEmail()) && row.getReasonCode() == PendingReasonCode.REBUILD_REFUSED)
                .findFirst().orElseThrow();

        // When: release-all runs
        client.post().uri(PENDING + "/release").header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).exchange()
                .expectStatus().isEqualTo(200);

        // Then: REBUILD_REFUSED is untouched by release-all (C3)
        assertThat(pendingTradeRepository.findById(refused.getId()).orElseThrow().getStatus())
                .isEqualTo(PendingTradeStatus.PENDING);

        // When: the user resolves the REBUILD_REFUSED row with RECORD
        client.post().uri(PENDING + "/" + refused.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "RECORD")).exchange().expectStatus().isEqualTo(200);

        // Then: both 2020 INFY buys are now recorded as standing alongside the 2021 V1 trade
        assertThat(pendingTradeRepository.findById(refused.getId()).orElseThrow().getStatus())
                .isEqualTo(PendingTradeStatus.RECORDED);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM portfolio.transactions WHERE email = ? AND stock_code = 'INFY'", Integer.class, EMAIL))
                .isEqualTo(3);
    }

    @Test
    void templateUpload_whenLateRebuildIsRefusedV1Flow_letsTradeStand() throws IOException {
        // Given: INFY holds a V1-flow trade dated 2021-01-15
        recordV1Buy("INFY", 10, 1000, "2021-01-15");

        // When: the same 2020-03-01 buy arrives through a template upload
        byte[] workbook = templateWorkbook("INFY", "BUY", 5, 800, "2020-03-01");
        client.post().uri(UPLOADS).header("Authorization", "Bearer " + generateToken(EMAIL, "USER"))
                .contentType(MediaType.MULTIPART_FORM_DATA).body(UploadForm.ofWorkbook("trades.xlsx", workbook).parts()).exchange()
                .expectStatus().isEqualTo(200);

        // Then: the trade stands as recorded and no pending row is created
        assertThat(pendingTradeRepository.findAll().stream().filter(row -> EMAIL.equals(row.getEmail())).toList())
                .isEmpty();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM portfolio.transactions WHERE email = ? AND stock_code = 'INFY'", Integer.class, EMAIL))
                .isEqualTo(2);
    }

    private String recordV1Buy(String stock, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stock);
        body.put("stockName", stock);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", holder);
        body.put("transactionType", "BUY");
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(EMAIL, "USER"))
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange().expectStatus().isEqualTo(200);
        String id = jdbc.queryForObject(
                "SELECT id FROM portfolio.transactions WHERE email = ? AND stock_code = ?", String.class, EMAIL, stock);
        jdbc.update("UPDATE portfolio.transactions SET trade_flow = 'V1' WHERE id = ?", id);
        return id;
    }

    private static String[] csvRow(String stock, String date, String side, double quantity, double price, String id) {
        return new String[] {stock, isinFor(stock), date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), id, id, date + "T10:15:30"};
    }

    private void importZerodha(byte[] csv) {
        client.post().uri(uri -> uri.path(IMPORTS).queryParam("brokerName", "ZERODHA").queryParam("accountHolderId", holder).build())
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.csv", csv).parts()).exchange().expectStatus().isEqualTo(200);
    }

    private byte[] templateWorkbook(String stock, String side, double quantity, double price, String date) throws IOException {
        String[] columns = {"EMAIL", "STOCK CODE", "STOCK NAME", "EXCHANGE NAME", "BROKER NAME", "ACCOUNT HOLDER",
            "ASSET TYPE", "PRICE", "QUANTITY", "TRANSACTION TYPE", "TRANSACTION DATE", "BROKER CHARGES", "MISC CHARGES"};
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            List.of("Q1", "Q2", "Q3", "Q4").forEach(workbook::createSheet);
            Sheet sheet = workbook.getSheet("Q1");
            Row header = sheet.createRow(0);
            for (int i = 0; i < columns.length; i++) {
                header.createCell(i).setCellValue(columns[i]);
            }
            CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.getCreationHelper().createDataFormat().getFormat("yyyy-MM-dd"));
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue(EMAIL);
            row.createCell(1).setCellValue(stock);
            row.createCell(2).setCellValue(stock + " Ltd");
            row.createCell(3).setCellValue("NSE");
            row.createCell(4).setCellValue("ZERODHA");
            row.createCell(5).setCellValue(HOLDER_NAME);
            row.createCell(6).setCellValue("EQUITY");
            row.createCell(7).setCellValue(price);
            row.createCell(8).setCellValue(quantity);
            row.createCell(9).setCellValue(side);
            row.createCell(10).setCellValue(Date.valueOf(date));
            row.getCell(10).setCellStyle(dateStyle);
            row.createCell(11).setCellValue(0.0);
            row.createCell(12).setCellValue(0.0);
            workbook.write(out);
            return out.toByteArray();
        }
    }
}
