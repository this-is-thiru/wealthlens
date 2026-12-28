package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.integration.portfolio.BrokerImportIntegrationTest.FUND_HEADER_B;
import static com.thiru.wealthlens.integration.portfolio.BrokerImportIntegrationTest.alias;
import static com.thiru.wealthlens.integration.portfolio.BrokerImportIntegrationTest.ipoRow;
import static com.thiru.wealthlens.integration.portfolio.BrokerImportIntegrationTest.regularRow;
import static com.thiru.wealthlens.integration.portfolio.BrokerImportIntegrationTest.tradebook;
import static com.thiru.wealthlens.integration.portfolio.BrokerImportIntegrationTest.upstox;
import static com.thiru.wealthlens.integration.portfolio.BrokerImportIntegrationTest.upstoxWorkbook;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

/**
 * The kinds of row the owner's full files hold and the first samples did not (W-540q8), in made-up files: a trade-for-trade share and a
 * buyback from Zerodha; allotments, trades on BSE, and shares and funds in one statement from Upstox.
 */
class BrokerImportRowKindsIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "row-kinds@example.com";
    private static final String ADMIN = "row-kinds-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String BOND_SCRIP = "800001";
    private static final String IPO_SCRIP = "500001";
    private static final String SHARE_SCRIP = "500002";
    private static final String FUND_SCRIP = "F000A01AB1";

    @Autowired
    private PendingTradeRepository pendingTradeRepository;
    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    @Autowired
    private CorporateActionLegRepository corporateActionLegRepository;

    @Test
    void importTrades_whenATradeForTradeShareIsBoughtAndSoldOnOneDay_recordsTwoDeliveries() {
        // Given — BSE's T series: 10 bought and 4 sold on one day
        setStart("ZERODHA");
        register("ACME", "ZERODHA", "BROKER_SYMBOL", "ACME");
        String[] buy = regularRow("ACME", isinFor("ACME"), "2025-05-02", "buy", 10, 100);
        String[] sale = regularRow("ACME", isinFor("ACME"), "2025-05-02", "sell", 4, 110);
        for (String[] row : List.of(buy, sale)) {
            row[3] = "BSE";
            row[5] = "T";
        }

        // When
        importFile("ZERODHA", tradebook(buy, sale)).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("2 recorded").doesNotContain("intraday"));

        // Then
        assertThat(trades()).extracting(TransactionEntity::getTradeNature).containsOnly(TradeNature.DELIVERY);
        assertThat(lots()).singleElement().extracting(AssetEntity::getQuantity).isEqualTo(6.0);
    }

    /** Bought at 3,000 and bought back at 4,000 with no charges: a gain of 1,000. */
    @Test
    void importTrades_whenAZerodhaBuybackIsInsideAStoredWindow_holdsItUntilTheOwnerAnswers() {
        // Given
        setStart("ZERODHA");
        register("BUYCO", "ZERODHA", "BROKER_SYMBOL", "BUYCO");
        storeBuyback();
        byte[] file = tradebook(regularRow("BUYCO", isinFor("BUYCO"), "2025-05-02", "buy", 1, 3000), buybackRow());

        // When
        importFile("ZERODHA", file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 recorded").contains("1 held").contains("the file names no exchange for this buyback; NSE is recorded"));

        // Then
        assertThat(pendingTradeRepository.findAll()).singleElement()
                .satisfies(row -> assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.INSIDE_TENDER_WINDOW));

        // When — the owner says the company bought it back
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + pendingTradeRepository.findAll().getFirst().getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "TENDER", "acceptedQuantity", 1)).exchange().expectStatus().isEqualTo(200);

        // Then
        TradeOutcomeEntity outcome = tradeOutcomeRepository.findByEmail(USER).getFirst();
        assertThat(outcome.getDisposalCorporateAction()).isEqualTo(CorporateActionType.BUYBACK);
        assertMoney(1000, outcome.getNetProfit());
        importFile("ZERODHA", file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 recorded, 2 already recorded"));
    }

    @Test
    void importTrades_whenNoBuybackIsStoredForAZerodhaBuybackRow_refusesTheFile() {
        // Given
        setStart("ZERODHA");
        register("BUYCO", "ZERODHA", "BROKER_SYMBOL", "BUYCO");
        byte[] file = tradebook(regularRow("BUYCO", isinFor("BUYCO"), "2025-05-02", "buy", 1, 3000), buybackRow());

        // When / Then — the header is row 15, so the buyback is row 17
        importFile("ZERODHA", file).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("Row 17: a buyback of BUYCO on 2025-06-10"))
                .jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("record the company's buyback first"))
                .jsonPath("$.refusal.reason").isEqualTo("BUYBACK_NOT_ON_FILE").jsonPath("$.refusal.row").isEqualTo(17)
                .jsonPath("$.refusal.stock").isEqualTo("BUYCO").jsonPath("$.refusal.day").isEqualTo("2025-06-10");
        assertThat(trades()).isEmpty();
    }

    @Test
    void importTrades_whenAnIpoRowsStockIsNotOnFile_holdsItAndRecordsTheCreditOnceItIs() {
        // Given — 12 allotted at 250, credited on 1 May, and 5 sold on 5 May; neither the symbol nor the ISIN is on file
        setStart("ZERODHA");
        byte[] file = tradebook(ipoRow("IPOCO", "2025-05-02", 12, 250.0),
                regularRow("IPOCO", isinFor("IPOCO"), "2025-05-05", "sell", 5, 300.0));

        // When — the file is sent twice
        importFile("ZERODHA", file, "IPOCO:2025-05-01").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 IPO credits recorded, 0 already recorded, 1 held until its stock is on file"));
        importFile("ZERODHA", file, "IPOCO:2025-05-01").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 IPO credits recorded, 1 already recorded"));

        // Then — both rows held, once each
        assertThat(pendingTradeRepository.findAll()).hasSize(2)
                .allSatisfy(row -> assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.UNKNOWN_INSTRUMENT));
        assertThat(securityMovementRepository.findByEmail(USER)).isEmpty();

        // When
        register("IPOCO", "ZERODHA", "BROKER_SYMBOL", "IPOCO");

        // Then — a credit on its own date, not a purchase, and the sale takes 5 of its 12 shares
        assertThat(securityMovementRepository.findByEmail(USER)).singleElement().satisfies(movement -> {
            assertThat(movement.getReasonCode()).isEqualTo(MovementReasonCode.IPO_CREDIT);
            assertThat(movement.getMovementDate()).isEqualTo(LocalDate.of(2025, 5, 1));
        });
        assertThat(trades()).singleElement()
                .extracting(TransactionEntity::getTransactionType).isEqualTo(TransactionType.SELL);
        assertThat(lots()).singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(7.0));
        importFile("ZERODHA", file, "IPOCO:2025-05-01").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 IPO credits recorded, 1 already recorded"));
    }

    @Test
    void importTrades_whenABuybacksStockIsNotOnFile_neverBecomesAMarketSale() {
        // Given — a buyback by a stock not on file, whose event is not stored either
        setStart("ZERODHA");
        byte[] file = tradebook(regularRow("BUYCO", isinFor("BUYCO"), "2025-05-02", "buy", 1, 3000), buybackRow());
        importFile("ZERODHA", file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 recorded").contains("2 held"));

        // When — the stock is put on file
        register("BUYCO", "ZERODHA", "BROKER_SYMBOL", "BUYCO");

        // Then — the purchase is recorded; the buyback waits for its event, and is not recorded as a sale even when asked
        assertThat(trades()).singleElement().extracting(TransactionEntity::getTransactionType).isEqualTo(TransactionType.BUY);
        PendingTradeEntity buyback = open();
        assertThat(buyback.getReason()).contains("no stored buyback's window covers that date");
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + buyback.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "RECORD")).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("it is not recorded as a market sale"));

        // When — the event is stored and the held rows released
        storeBuyback();
        client.post().uri("/api/v1/me/portfolio/pending-trades/release").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200);

        // Then — it waits for the accepted quantity, as every buyback does
        assertThat(open().getReasonCode()).isEqualTo(PendingReasonCode.INSIDE_TENDER_WINDOW);
        assertThat(trades()).hasSize(1);
    }

    private PendingTradeEntity open() {
        return pendingTradeRepository.findAll().stream().filter(row -> row.getStatus() == PendingTradeStatus.PENDING).findFirst().orElseThrow();
    }

    @Test
    void importTrades_whenAnUpstoxStatementHoldsAllotments_recordsThemAsCreditsWithoutCharges() {
        // Given — newest first: 5 allotted shares sold on BSE, then their allotment, then a gold bond's; neither has a number or a time
        setStart("UPSTOX");
        putOnFile("GOLDBOND", AssetType.GOLD_BOND);
        register("GOLDBOND", "UPSTOX", "SCRIP_CODE", BOND_SCRIP);
        register("NEWCO", "UPSTOX", "SCRIP_CODE", IPO_SCRIP);
        byte[] file = upstox(new Object[] {45781.0, "Newco Ltd", 600.0, "BSE", "EQ", IPO_SCRIP, "Equity", "1001", "10:00:00", "Sell", 5.0, 120.0},
                new Object[] {45780.0, "Newco Ltd", 500.0, "NSE", "EQ", IPO_SCRIP, "Equity", "", "", "Buy", 5.0, 100.0},
                new Object[] {45779.0, "2.50%GOLDBONDS2030SR-I", 10000.0, "NSE", "EQ", BOND_SCRIP, "Equity", "", "", "Buy", 2.0, 5000.0});

        // When / Then — an allotment needs its credit date
        importFile("UPSTOX", file, IPO_SCRIP + ":2025-05-03").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("send ipoCreditDate=" + BOND_SCRIP + ":yyyy-MM-dd"));
        assertThat(lots()).isEmpty();

        // When
        importFile("UPSTOX", file, IPO_SCRIP + ":2025-05-03", BOND_SCRIP + ":2025-05-02").expectStatus().isEqualTo(200)
                .expectBody(String.class).value(answer -> assertThat(answer).contains("2 IPO credits recorded").contains("1 recorded"));

        // Then — the shares are sold on BSE and the bond is held at what was paid for it
        assertThat(lots()).singleElement().satisfies(lot -> {
            assertThat(lot.getStockCode()).isEqualTo("GOLDBOND");
            assertThat(lot.getAssetType()).isEqualTo(AssetType.GOLD_BOND);
            assertThat(lot.getQuantity()).isEqualTo(2.0);
            assertMoney(5000, lot.getPrice());
            assertMoney(0, lot.getBrokerCharges());
        });
        assertThat(trades()).singleElement().extracting(TransactionEntity::getExchangeName).isEqualTo("BSE");
        importFile("UPSTOX", file, IPO_SCRIP + ":2025-05-03", BOND_SCRIP + ":2025-05-02").expectStatus().isEqualTo(200)
                .expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 IPO credits recorded, 2 already recorded").contains("0 recorded, 1 already recorded"));
    }

    @Test
    void importTrades_whenAnUpstoxSaleHasNoTradeNumber_refusesTheFile() {
        // Given
        setStart("UPSTOX");
        register("NEWCO", "UPSTOX", "SCRIP_CODE", IPO_SCRIP);

        // When / Then
        importFile("UPSTOX", upstox(new Object[] {45780.0, "Newco Ltd", 500.0, "NSE", "EQ", IPO_SCRIP, "Equity", "", "", "Sell", 5.0, 100.0}))
                .expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("Row 11, Trade Num:"));
    }

    @Test
    void importTrades_whenAnUpstoxStatementMixesSharesAndFunds_recordsEachAsItsOwnType() {
        // Given — layout B, newest first: a sale to the company timed 00:00, a fund bought for 500.03, the shares bought
        setStart("UPSTOX");
        register("ACME", "UPSTOX", "SCRIP_CODE", SHARE_SCRIP);
        putOnFile("ACME_FUND", AssetType.MUTUAL_FUND);
        register("ACME_FUND", "UPSTOX", "SCRIP_CODE", FUND_SCRIP);
        byte[] file = upstoxWorkbook(FUND_HEADER_B, List.of(
                new Object[] {45781.0, "Acme Ltd", 440.0, "NSE", "EQ", SHARE_SCRIP, "Equity", 0.0, "", "2002", "00:00", "Sell", 4.0, 110.0},
                new Object[] {45780.0, "Acme Fund", 500.03, "BMF", "MF", FUND_SCRIP, "MF", 0.0, "", "", "", "Buy", 4.67, 107.16},
                new Object[] {45779.0, "Acme Ltd", 1000.0, "BSE", "EQ", SHARE_SCRIP, "Equity", 0.0, "", "2001", "10:00:00", "Buy", 10.0, 100.0}));

        // When
        importFile("UPSTOX", file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("3 recorded"));

        // Then
        assertThat(lots()).extracting(AssetEntity::getStockCode, AssetEntity::getAssetType, AssetEntity::getQuantity)
                .containsExactlyInAnyOrder(tuple("ACME", AssetType.EQUITY, 6.0),
                        tuple("ACME_FUND", AssetType.MUTUAL_FUND, 4.67));
        importFile("UPSTOX", file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 recorded, 3 already recorded"));
    }

    private static String[] buybackRow() {
        String[] row = regularRow("BUYCO", "", "2025-06-10", "sell", 1, 4000);
        row[3] = "UNKNOWN";
        row[10] = "BUYBACK";
        row[11] = "BUYBACK";
        return row;
    }

    private void storeBuyback() {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("BUYCO");
        action.setStockName("Buyco Ltd");
        action.setType(CorporateActionType.BUYBACK);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(LocalDate.of(2025, 5, 27));
        action.setWindowOpens(LocalDate.of(2025, 6, 2));
        action.setWindowCloses(LocalDate.of(2025, 6, 6));
        action.setWindowSettles(LocalDate.of(2025, 6, 11));
        action.setActionPrice("4000");
        action.setPriority(1);
        corporateActionRepository.save(action);
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setCorporateActionId(action.getId());
        leg.setLegIndex(0);
        leg.setKind(CorporateActionLegKind.CASH_PER_UNIT);
        leg.setCashPerUnit(new BigDecimal("4000"));
        corporateActionLegRepository.save(leg);
    }

    /** Each refusal's facts, which a page words and links by (W-823, W-825). */
    @Test
    void importTrades_whenTheFileIsRefused_answersTheReasonWithItsRowStockAndDay() {
        // Given
        register("IPOCO", "ZERODHA", "BROKER_SYMBOL", "IPOCO");
        byte[] ipo = tradebook(ipoRow("IPOCO", "2025-05-02", 12, 250.0));
        String[] unpriced = regularRow("IPOCO", isinFor("IPOCO"), "2025-05-02", "buy", 10, 100);
        unpriced[9] = "0";

        // When / Then — the header is row 15, so the first trade is row 16
        importFile("ZERODHA", tradebook(unpriced)).expectStatus().isEqualTo(400).expectBody()
                .jsonPath("$.refusal.reason").isEqualTo("ROW_NOT_READ").jsonPath("$.refusal.row").isEqualTo(16)
                .jsonPath("$.refusal.column").isEqualTo("Price");
        importFile("ZERODHA", ipo).expectStatus().isEqualTo(400).expectBody()
                .jsonPath("$.refusal.reason").isEqualTo("IMPORT_START_NOT_SET");
        setStart("ZERODHA");
        importFile("ZERODHA", ipo).expectStatus().isEqualTo(400).expectBody()
                .jsonPath("$.refusal.reason").isEqualTo("IPO_CREDIT_DATE_MISSING").jsonPath("$.refusal.row").isEqualTo(16)
                .jsonPath("$.refusal.stock").isEqualTo("IPOCO").jsonPath("$.refusal.day").isEqualTo("2025-05-02");
        importFile("ZERODHA", ipo, "OTHER:2025-05-01").expectStatus().isEqualTo(400).expectBody()
                .jsonPath("$.refusal.reason").isEqualTo("IPO_CREDIT_DATE_NOT_USED").jsonPath("$.refusal.stock").isEqualTo("OTHER");
    }

    private void register(String stockCode, String broker, String kind, String value) {
        Map<String, Object> brokersOwn = alias(value, stockCode);
        brokersOwn.put("kind", kind);
        brokersOwn.put("brokerName", broker);
        putOnFile(List.of(alias(isinFor(stockCode), stockCode), brokersOwn));
    }

    private void setStart(String broker) {
        String body = "{\"brokerName\":\"" + broker + "\",\"accountHolderId\":\"" + holderId(USER, HOLDER) + "\",\"startsOn\":\"2025-04-01\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + generateToken(USER)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private ResponseSpec importFile(String broker, byte[] file, String... creditDates) {
        UploadForm form = UploadForm.of("tradebook.xlsx", file).with("brokerName", broker).with("accountHolderId", holderId(USER, HOLDER));
        for (String creditDate : creditDates) {
            form.with("ipoCreditDate", creditDate);
        }
        return client.post().uri("/api/v1/me/portfolio/transactions/broker-imports").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.MULTIPART_FORM_DATA).body(form.parts()).exchange();
    }

    private List<TransactionEntity> trades() {
        return transactionRepository.findAll().stream().filter(trade -> USER.equals(trade.getEmail())).toList();
    }

    private List<AssetEntity> lots() {
        return portfolioRepository.findAll().stream().filter(lot -> USER.equals(lot.getEmail()) && lot.getQuantity() > 0).toList();
    }
}
