package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

/**
 * A broker-import row resembling a trade entered by hand is held for the owner's answer (W-440e1; D-1063 C16 C17, D-1064). The
 * workbooks are Zerodha's layout, as {@link BrokerImportIntegrationTest} builds them, with made-up ISINs and ids. The margin is the
 * owner's 0.05 (C17): 100.50 entered by hand and 100.45 in the file are one trade; 100.44 is another.
 */
@ExtendWith(OutputCaptureExtension.class)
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
    private PendingTradeRepository pendingTradeRepository;

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private UserChargeRepository userChargeRepository;

    @BeforeEach
    void registerTheInstrumentsAndTheStart() {
        putOnFile(List.of(alias(ACME_ISIN, "ACME"), alias(BETA_ISIN, "BETA")));
        send("PUT", USER, "/api/v1/me/portfolio/broker-import-starts",
                "{\"brokerName\":\"ZERODHA\",\"accountHolderId\":\"" + holderId(USER, HOLDER) + "\",\"startsOn\":\"2025-04-01\"}").statusCode(200);
    }

    @Test
    void importTrades_whenARowResemblesATradeEnteredByHand_holdsItAndRecordsTheRest(CapturedOutput output) {
        // Given — 100.50 by hand; the file writes 100.45, 0.05 apart
        String byHand = enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        byte[] file = tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), beta("2025-05-02", "buy", 3, 50, "T2"));

        // When
        importFile(file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 recorded, 0 already recorded").contains("1 held for your answer"));

        // Then — BETA recorded; the ACME row held, naming the trade it resembles
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getStockCode).containsExactlyInAnyOrder("ACME", "BETA");
        List<PendingTradeEntity> held = heldOf(USER);
        assertThat(held).singleElement().satisfies(row -> {
            assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.RESEMBLES_RECORDED);
            assertThat(row.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
            assertThat(row.getResemblesId()).isEqualTo(byHand);
            assertThat(row.getFileRow()).isEqualTo(16);
            assertThat(row.getReason()).contains(byHand).contains("100.5");
        });
        assertThat(output.getAll()).contains("BROKER_IMPORT trade held: RESEMBLES_RECORDED " + held.getFirst().getId())
                .doesNotContain("Resembles your", "ACME");
        DocumentContext page = JsonPath.parse(send("GET", USER, "/api/v1/me/portfolio/pending-trades", null).statusCode(200).body());
        assertThat(page.<List<Object>>read("$.content[*].id")).containsExactly(held.getFirst().getId());
        assertThat(page.read("$.content[0].status", String.class)).isEqualTo("PENDING");
    }

    @Test
    void importTrades_whenThePricesAreTheMarginApartInBinary_holdsIt() {
        // Given — 250.30 − 250.25 is 0.05 written, but 0.0500000000000114 as doubles subtract
        enterByHand("BETA", "BUY", 2, 250.30, "2025-05-02");

        // When / Then
        importFile(tradebook(beta("2025-05-02", "buy", 2, 250.25, "T1"))).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 held"));
    }

    @Test
    void importTrades_whenThePriceDiffersByMoreThanTheMargin_recordsIt() {
        // Given — 100.50 by hand; the file writes 100.44, 0.06 apart
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");

        // When / Then
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.44, "T1"))).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 recorded"));
        assertThat(transactionsOf(USER)).hasSize(2);
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenTheSideDateOrQuantityDiffers_recordsIt() {
        // Given — one field apart each
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        byte[] file = tradebook(acme("2025-05-03", "buy", 10, 100.50, "T1"), acme("2025-05-02", "buy", 11, 100.50, "T2"));

        // When / Then
        importFile(file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("2 recorded"));
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenTheTradeIsACorporateActionsOrAnImportsOwn_recordsIt() {
        // Given — a bonus row and an earlier import's row, each matching the file's rows but entered by neither hand nor upload
        TransactionEntity bonus = new TransactionEntity();
        bonus.setEmail(USER);
        bonus.setStockCode("ACME");
        bonus.setBrokerName(BrokerName.ZERODHA);
        bonus.setAccountHolderId(holderId(USER, HOLDER));
        bonus.setAssetType(AssetType.EQUITY);
        bonus.setTransactionType(TransactionType.BUY);
        bonus.setQuantity(10.0);
        bonus.setPrice(0);
        bonus.setTransactionDate(LocalDate.of(2025, 5, 2));
        bonus.setCorporateActionType(CorporateActionType.BONUS);
        saveTransaction(bonus);
        importFile(tradebook(beta("2025-05-02", "buy", 3, 50, "T1"))).expectStatus().isEqualTo(200);

        // When — the same BETA trade under another order id, and an ACME buy at 0.05 against the bonus's 0
        importFile(tradebook(acme("2025-05-02", "buy", 10, 0.05, "T2"), beta("2025-05-02", "buy", 3, 50, "T3")))
                .expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("2 recorded"));

        // Then
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenATemplateUploadRowResembles_holdsIt() {
        // Given — a row the template upload recorded carries the upload's key
        String uploaded = enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        TransactionEntity row = transactionRepository.findById(uploaded).orElseThrow();
        row.setIdempotencyKey("upload-trade:made-up:1");
        saveTransaction(row);

        // When / Then
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.50, "T1"))).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 held"));
        assertThat(heldOf(USER)).singleElement().extracting(PendingTradeEntity::getResemblesId).isEqualTo(uploaded);
    }

    @Test
    void importTrades_whenALaterRowIsOfAHeldStock_holdsItWaitingAndRecordsNoSale() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        byte[] file = tradebook(acme("2025-06-10", "sell", 4, 120, "T2"), acme("2025-05-02", "buy", 10, 100.45, "T1"));

        // When
        importFile(file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 recorded").contains("2 held"));

        // Then — the sale waits; the lot entered by hand is whole
        assertThat(heldOf(USER)).extracting(PendingTradeEntity::getReasonCode, PendingTradeEntity::getStatus)
                .containsExactly(tuple(PendingReasonCode.RESEMBLES_RECORDED, PendingTradeStatus.PENDING), tuple(PendingReasonCode.WAITING_BEHIND, PendingTradeStatus.PENDING));
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(10.0);
    }

    @Test
    void whileARowIsHeld_otherStocksImportAndUploadWhileSameStockWaitsOrRefuses() {
        // Given — ACME has a held row (C3, R6: blocking is per holding key, never user-wide)
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).expectStatus().isEqualTo(200);

        // When / Then — BETA imports and uploads cleanly; V2 ACME is refused; another ACME import row waits behind
        importFile(tradebook(beta("2025-05-03", "buy", 1, 50, "T9"))).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 recorded"));
        uploadFile(upload(new Object[] {"BETA", 55.0, 2.0, "BUY", "2025-05-04"})).expectStatus().isEqualTo(200)
                .expectBody(String.class).value(answer -> assertThat(answer).contains("1 recorded"));
        importFile(tradebook(acme("2025-05-05", "buy", 2, 102, "T10"))).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 held"));
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(trade("ACME", "BUY", 1, 90, "2025-05-03")).exchange()
                .expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("ACME with ZERODHA for this account holder"))
                .jsonPath("$.refusal.reason").isEqualTo("TRADES_WAITING").jsonPath("$.refusal.stockCode").isEqualTo("ACME")
                .jsonPath("$.refusal.brokerName").isEqualTo("ZERODHA")
                .jsonPath("$.refusal.pendingTradeIds").isEqualTo(heldOf(USER).stream().map(PendingTradeEntity::getId).toList());
        enterByHand("BETA", "BUY", 1, 50, "2025-05-05");
    }

    @Test
    void answer_whenTheSameTrade_dropsTheRowRecordsTheWaitingSaleAndTheFileSentAgainRecordsNothing() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        byte[] file = tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-06-10", "sell", 4, 120, "T2"));
        importFile(file).expectStatus().isEqualTo(200);

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "SAME_TRADE").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("resolved as SAME_TRADE").contains("1 waiting rows recorded"));

        // Then — the sale took 4 of the lot entered by hand; the file again records nothing
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(6.0);
        assertThat(transactionsOf(USER)).hasSize(2);
        assertThat(heldOf(USER)).extracting(PendingTradeEntity::getReasonCode, PendingTradeEntity::getStatus)
                .containsExactly(tuple(PendingReasonCode.RESEMBLES_RECORDED, PendingTradeStatus.SAME_TRADE));
        importFile(file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 recorded, 2 already recorded"));
    }

    @Test
    void answer_whenADifferentTrade_recordsItThenTheWaitingRows() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-06-10", "sell", 4, 120, "T2")))
                .expectStatus().isEqualTo(200);

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("recorded"));

        // Then — 10 by hand, 10 imported, 4 sold; the two file rows keep 10:15:30 IST, 04:45:30 UTC, and the trade entered by
        // hand has no time (W-466)
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(16.0);
        assertThat(transactionsOf(USER)).hasSize(3);
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getOrderExecutionTime).containsExactlyInAnyOrder(null,
                LocalDateTime.parse("2025-05-02T04:45:30"), LocalDateTime.parse("2025-06-10T04:45:30"));
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void answer_whenAWaitingRowResemblesAnotherTradeEnteredByHand_holdsItInItsTurn() {
        // Given — two trades by hand; the file's second waits behind its first
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        String second = enterByHand("ACME", "BUY", 5, 101, "2025-05-20");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-05-20", "buy", 5, 101.02, "T2")))
                .expectStatus().isEqualTo(200);

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 waiting rows recorded").contains("is held"));

        // Then
        assertThat(heldOf(USER)).singleElement().satisfies(row -> {
            assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.RESEMBLES_RECORDED);
            assertThat(row.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
            assertThat(row.getResemblesId()).isEqualTo(second);
        });
    }

    @Test
    void answer_whenTheRowWaitsOrIsAnotherUsers_refusesIt() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-06-10", "sell", 4, 120, "T2")))
                .expectStatus().isEqualTo(200);
        List<PendingTradeEntity> held = heldOf(USER);

        // When / Then
        answer(USER, held.get(1).getId(), "SAME_TRADE").expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("waits behind an earlier ACME"));
        answer(OTHER, held.getFirst().getId(), "SAME_TRADE").expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("No pending trade"));
        assertThat(heldOf(USER)).extracting(PendingTradeEntity::getReasonCode, PendingTradeEntity::getStatus)
                .containsExactly(tuple(PendingReasonCode.RESEMBLES_RECORDED, PendingTradeStatus.PENDING), tuple(PendingReasonCode.WAITING_BEHIND, PendingTradeStatus.PENDING));
    }

    @Test
    void answer_whenAWaitingBrokerSaleIsShortOnRelease_holdsItWithItsQuantities() {
        // Given — the waiting sale of 15 has only the 10 entered by hand once the imported buy is dropped
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-06-10", "sell", 15, 120, "T2")))
                .expectStatus().isEqualTo(200);

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "SAME_TRADE").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 waiting rows recorded").contains("10 held on 2025-06-10, 15 sold"));

        // Then
        assertThat(heldOf(USER)).extracting(PendingTradeEntity::getReasonCode, PendingTradeEntity::getStatus)
                .containsExactly(tuple(PendingReasonCode.RESEMBLES_RECORDED, PendingTradeStatus.SAME_TRADE),
                        tuple(PendingReasonCode.EXCEEDS_HOLDING, PendingTradeStatus.PENDING));
        assertThat(heldOf(USER).get(1).getResemblesId()).isNull();
        assertThat(heldOf(USER).get(1).getReasonCode()).isEqualTo(PendingReasonCode.EXCEEDS_HOLDING);
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(10.0);
    }

    @Test
    void uploadTransactions_whenATemplateSaleHasNoAvailableLots_refusesIt() {
        // Given
        byte[] sheet = upload(new Object[] {"ACME", 120.0, 4.0, "SELL", "2025-06-10"});

        // When / Then
        uploadFile(sheet).expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Not enough DELIVERY holdings of ACME to sell: 0 held, 4 sold"));
        assertThat(heldOf(USER)).isEmpty();
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void answer_whenV2RefusesTheAnsweredRow_keepsItHeld() {
        // Given — everything bought by hand was sold by hand; the file's sale resembles that sale
        enterByHand("ACME", "BUY", 10, 100, "2025-05-01");
        enterByHand("ACME", "SELL", 10, 120, "2025-06-10");
        importFile(tradebook(acme("2025-06-10", "sell", 10, 120.02, "T1"))).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 held"));

        // When / Then — a second sale of 10 has no lot
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("it stays pending"));
        assertThat(heldOf(USER)).extracting(PendingTradeEntity::getReasonCode, PendingTradeEntity::getStatus)
                .containsExactly(tuple(PendingReasonCode.RESEMBLES_RECORDED, PendingTradeStatus.PENDING));
    }

    @Test
    void answer_whenAReleaseWasCutShort_letsTheFirstWaitingRowBeAnswered() {
        // Given — the held row gone with its waiting rows left, as a release stopped part-way leaves them
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-05-20", "buy", 2, 99, "T2"),
                acme("2025-06-10", "sell", 4, 120, "T3")))
                .expectStatus().isEqualTo(200);
        pendingTradeRepository.delete(heldOf(USER).getFirst());
        List<PendingTradeEntity> waiting = heldOf(USER);

        // When / Then — the second waiting row still waits behind the first
        answer(USER, waiting.get(1).getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(400).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("waits behind"));
        answer(USER, waiting.getFirst().getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 waiting rows recorded"));
        assertThat(heldOf(USER)).isEmpty();
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(8.0);
    }

    @Test
    void performPendingCorporateActions_whenOneStockHasHeldRows_skipsItsActionAndAppliesTheOthers() {
        // Given — splits of ACME and BETA in the quarter, 10 ACME and 3 BETA held, and an ACME row waiting for an answer
        split("ACME");
        split("BETA");
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        enterByHand("BETA", "BUY", 3, 50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).expectStatus().isEqualTo(200);

        // When
        DocumentContext answer = JsonPath.parse(send("PUT", USER, "/api/v1/me/corporate-actions/perform",
                "{\"month\":\"APRIL\",\"year\":2025,\"brokerName\":\"ZERODHA\"}").statusCode(200).body());

        // Then — two for one: BETA's 3 are 6, and ACME's 10 are untouched
        assertThat(answer.<List<String>>read("$.actions[?(@.stockCode == 'ACME')].outcome")).containsExactly("SKIPPED");
        assertThat(answer.<List<String>>read("$.actions[?(@.stockCode == 'ACME')].reason")).singleElement().asString()
                .contains("ACME with ZERODHA has trades held");
        assertThat(answer.<List<String>>read("$.actions[?(@.stockCode == 'ACME')].skipReason")).containsExactly("TRADES_WAITING");
        assertThat(answer.<List<String>>read("$.actions[?(@.stockCode == 'BETA')].outcome")).containsExactly("PERFORMED");
        assertThat(lotsOf(USER)).extracting(AssetEntity::getStockCode, AssetEntity::getQuantity)
                .containsExactlyInAnyOrder(tuple("ACME", 10.0), tuple("BETA", 6.0));
    }

    @Test
    void addTransactionV2_whenAnEarlierSplitWaitsForAnotherHoldersRow_isRefusedAndRecordsNothing() {
        // Given — a split of ACME, and a waiting ACME row of the first holder
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).expectStatus().isEqualTo(200);
        split("ACME");
        Map<String, Object> secondHolders = trade("ACME", "BUY", 1, 60, "2025-07-01");
        secondHolders.put("accountHolderId", holderId(USER, "Holder Two"));

        // When / Then — the split is due before the trade and cannot be applied, so neither is recorded
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(secondHolders).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("ACME with ZERODHA has trades held"));
        assertThat(transactionsOf(USER)).hasSize(1);
        assertThat(lotsOf(USER)).extracting(AssetEntity::getQuantity).containsExactly(10.0);
    }

    /** One old share becomes two, on 20 June 2025. */
    private void split(String stockCode) {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode(stockCode);
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRatio("2:1");
        split.setRecordDate(LocalDate.of(2025, 6, 20));
        split.setExDate(LocalDate.of(2025, 6, 20));
        split.setPriority(1);
        corporateActionRepository.save(split);
    }

    @Test
    void performCorporateAction_whenANameChangeReachesAHeldRow_renamesIt() {
        // Given
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).expectStatus().isEqualTo(200);
        CorporateActionDto rename = new CorporateActionDto();
        rename.setStockCode("ACME");
        rename.setStockName("Acme Ltd");
        rename.setType(CorporateActionType.NAME_OR_SYMBOL_CHANGE);
        rename.setToStockCode("ACMEX");
        rename.setToStockName("Acme Extra Ltd");
        rename.setRecordDate(LocalDate.of(2025, 7, 1));
        rename.setExDate(LocalDate.of(2025, 7, 1));

        // When
        corporateActionService.performCorporateAction(corporateActionRepository.save(rename.getAsEntity()).getId());

        // Then
        assertThat(heldOf(USER)).singleElement().satisfies(row -> {
            assertThat(row.getStockCode()).isEqualTo("ACMEX");
            assertThat(row.getStockName()).isEqualTo("Acme Extra Ltd");
        });
    }

    @Test
    void addTransactionV2_whenItResemblesAnImportedTrade_holdsIt() {
        // Given — imported at 50; entered by hand at 50.03
        importFile(tradebook(beta("2025-05-02", "buy", 3, 50, "T1"))).expectStatus().isEqualTo(200);
        String imported = transactionsOf(USER).getFirst().getId();

        // When
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(trade("BETA", "BUY", 3, 50.03, "2025-05-02")).exchange()
                .expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Held for your answer, not recorded").contains("imported from a broker's file"));

        // Then
        assertThat(transactionsOf(USER)).hasSize(1);
        assertThat(heldOf(USER)).singleElement().satisfies(row -> {
            assertThat(row.getSource()).isEqualTo(HeldTradeSource.BY_HAND);
            assertThat(row.getTradeFlow()).isEqualTo(TradeFlow.V2);
            assertThat(row.getResemblesId()).isEqualTo(imported);
            assertThat(row.getFileRow()).isNull();
        });
        DocumentContext page = JsonPath.parse(send("GET", USER, "/api/v1/me/portfolio/pending-trades", null).statusCode(200).body());
        assertThat(page.read("$.content[0].source", String.class)).isEqualTo("BY_HAND");
    }

    @Test
    void addTransactionV2_whenItResemblesOnlyATradeEnteredByHand_recordsIt() {
        // Given — the same trade entered twice by hand, each with its own key
        Map<String, Object> first = trade("BETA", "BUY", 3, 50, "2025-05-02");
        first.put("idempotencyKey", "by-hand-1");
        Map<String, Object> second = trade("BETA", "BUY", 3, 50, "2025-05-02");
        second.put("idempotencyKey", "by-hand-2");

        // When
        for (Map<String, Object> trade : List.of(first, second)) {
            client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(trade).exchange().expectStatus().isEqualTo(200);
        }

        // Then — two trades by hand are two trades
        assertThat(transactionsOf(USER)).hasSize(2);
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void addTransactionV2_whenAHeldTradeIsSentAgainWithItsKey_holdsItOnce() {
        // Given
        importFile(tradebook(beta("2025-05-02", "buy", 3, 50, "T1"))).expectStatus().isEqualTo(200);
        Map<String, Object> byHand = trade("BETA", "BUY", 3, 50, "2025-05-02");
        byHand.put("idempotencyKey", "by-hand-1");
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(byHand).exchange().expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Held for your answer"));
        answer(USER, heldOf(USER).getFirst().getId(), "SAME_TRADE").expectStatus().isEqualTo(200);

        // When / Then — sent again once answered: neither held again nor recorded
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(byHand).exchange().expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Already held"));
        assertThat(heldOf(USER)).extracting(PendingTradeEntity::getReasonCode, PendingTradeEntity::getStatus)
                .containsExactly(tuple(PendingReasonCode.RESEMBLES_RECORDED, PendingTradeStatus.SAME_TRADE));
        assertThat(transactionsOf(USER)).hasSize(1);
    }

    @Test
    void answer_whenATradeHeldAsV1IsADifferentTrade_recordsItThroughV2() {
        // Given — a trade held before W-416c, stored as V1's (at 50.02: at 50 its fingerprint would be the import's, a repeat)
        importFile(tradebook(beta("2025-05-02", "buy", 3, 50, "T1"))).expectStatus().isEqualTo(200);
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(trade("BETA", "BUY", 3, 50.02, "2025-05-02")).exchange()
                .expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Held for your answer"));
        PendingTradeEntity held = heldOf(USER).getFirst();
        held.setTradeFlow(TradeFlow.V1);
        pendingTradeRepository.save(held);

        // When
        answer(USER, held.getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("recorded"));

        // Then — V2 keeps a lot per buy: the import's 3 and the answered 3
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getTradeFlow).containsExactly(TradeFlow.V2, TradeFlow.V2);
        assertThat(lotsOf(USER)).extracting(AssetEntity::getQuantity).containsExactlyInAnyOrder(3.0, 3.0);
    }

    @Test
    void uploadTransactions_whenARowResemblesAnImportedTrade_holdsItAndTheLaterRowsOfItsStock() {
        // Given — ACME imported at 100.45; the upload's ACME buy at 100.50, its sale after it, and a BETA buy
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).expectStatus().isEqualTo(200);
        byte[] sheet = upload(new Object[] {"ACME", 100.50, 10.0, "BUY", "2025-05-02"}, new Object[] {"ACME", 120.0, 4.0, "SELL", "2025-06-10"},
                new Object[] {"BETA", 50.0, 1.0, "BUY", "2025-05-03"});

        // When
        uploadFile(sheet).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 recorded, 0 already recorded").contains("2 held for your answer"));

        // Then — the held buy and its waiting sale; the answer releases the sale through V2, the upload's flow (W-416b, D-1186 C2a)
        assertThat(heldOf(USER)).extracting(PendingTradeEntity::getReasonCode, PendingTradeEntity::getStatus)
                .containsExactly(tuple(PendingReasonCode.RESEMBLES_RECORDED, PendingTradeStatus.PENDING), tuple(PendingReasonCode.WAITING_BEHIND, PendingTradeStatus.PENDING));
        assertThat(heldOf(USER)).allSatisfy(row -> assertThat(row.getTradeFlow()).isEqualTo(TradeFlow.V2));
        answer(USER, heldOf(USER).getFirst().getId(), "SAME_TRADE").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 waiting rows recorded"));
        assertThat(lotsOf(USER).stream().filter(lot -> "ACME".equals(lot.getStockCode())).mapToDouble(AssetEntity::getQuantity).sum())
                .isEqualTo(6.0);

        // And — the upload sent again records nothing
        uploadFile(sheet).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 recorded, 3 already recorded"));
        assertThat(transactionsOf(USER)).hasSize(3);
    }

    @Test
    void uploadTransactions_whenTwoBuysShareADayThenOneSells_keepsALotPerBuyAndPricesTheSale() {
        // Given — two ACME buys on one day, then a sale of 4 (W-416b, D-1186 C2a: the upload records through V2)
        byte[] sheet = upload(new Object[] {"ACME", 100.0, 10.0, "BUY", "2025-05-02"}, new Object[] {"ACME", 101.0, 5.0, "BUY", "2025-05-02"},
                new Object[] {"ACME", 120.0, 4.0, "SELL", "2025-06-10"});

        // When
        uploadFile(sheet).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("3 recorded"));

        // Then — FIFO takes the 4 from the first lot: 10 − 4 = 6 left in it and the second untouched at 5. V1 merged the two buys into
        // one lot of 15 and left 11, and recorded no charge for its sale.
        assertThat(lotsOf(USER)).extracting(AssetEntity::getQuantity).containsExactlyInAnyOrder(6.0, 5.0);
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getTradeFlow).containsOnly(TradeFlow.V2);
        assertThat(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(USER)).extracting(UserChargeEntity::getEvent)
                .contains(ChargeEvent.SELL);
    }

    @Test
    void answer_whenAWaitingUploadRowResemblesAnotherImportedTrade_holdsItInItsTurn() {
        // Given — two ACME buys imported; the upload's first resembles the first, its second waits behind it
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"), acme("2025-05-20", "buy", 5, 101.02, "T2")))
                .expectStatus().isEqualTo(200);
        String second = transactionsOf(USER).stream().filter(trade -> trade.getQuantity() == 5.0).findFirst().orElseThrow().getId();
        uploadFile(upload(new Object[] {"ACME", 100.50, 10.0, "BUY", "2025-05-02"}, new Object[] {"ACME", 101.0, 5.0, "BUY", "2025-05-20"}))
                .expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("2 held"));

        // When
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("imported from a broker's file"));

        // Then
        assertThat(heldOf(USER)).singleElement().satisfies(row -> {
            assertThat(row.getReasonCode()).isEqualTo(PendingReasonCode.RESEMBLES_RECORDED);
            assertThat(row.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
            assertThat(row.getResemblesId()).isEqualTo(second);
        });
    }

    @Test
    void addTransactionV2_whenAHeldTradeRecordedIsSentAgain_answersTheRepeat() {
        // Given — held, then answered as a trade of its own
        importFile(tradebook(beta("2025-05-02", "buy", 3, 50, "T1"))).expectStatus().isEqualTo(200);
        Map<String, Object> byHand = trade("BETA", "BUY", 3, 50.03, "2025-05-02");
        byHand.put("idempotencyKey", "by-hand-1");
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(byHand).exchange().expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Held for your answer"));
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(200);

        // When / Then — the flow answers the repeat; nothing is held again
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(byHand).exchange().expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("already recorded"));
        assertThat(heldOf(USER)).isEmpty();
        assertThat(transactionsOf(USER)).hasSize(2);
    }

    @Test
    void uploadTransactions_whenAHeldRowRecordedIsSentAgain_recordsNothing() {
        // Given — held, then answered as a trade of its own
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).expectStatus().isEqualTo(200);
        byte[] sheet = upload(new Object[] {"ACME", 100.50, 10.0, "BUY", "2025-05-02"});
        uploadFile(sheet).expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("1 held"));
        answer(USER, heldOf(USER).getFirst().getId(), "DIFFERENT_TRADE").expectStatus().isEqualTo(200);

        // When / Then
        uploadFile(sheet).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 recorded, 1 already recorded"));
        assertThat(heldOf(USER)).isEmpty();
    }

    @Test
    void whenATradeByHandIsRefusedByItsChecks_itIsNotHeld() {
        // Given — the imported trade, and the same trade by hand on an exchange equity is not accepted on
        importFile(tradebook(beta("2025-05-02", "buy", 3, 50, "T1"))).expectStatus().isEqualTo(200);
        Map<String, Object> onLse = trade("BETA", "BUY", 3, 50.03, "2025-05-02");
        onLse.put("exchangeName", "LSE");

        // When / Then
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(onLse).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("LSE"));
        byte[] sheet = upload(new Object[] {"BETA", 50.03, 3.0, "BUY", "2025-05-02"});
        uploadFile(edited(sheet)).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("Row 2"))
                .jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("LSE"));
        assertThat(heldOf(USER)).isEmpty();
    }

    private void recordAcmeRename() {
        CorporateActionDto rename = new CorporateActionDto();
        rename.setStockCode("ACME");
        rename.setStockName("Acme Ltd");
        rename.setType(CorporateActionType.NAME_OR_SYMBOL_CHANGE);
        rename.setToStockCode("ACMEX");
        rename.setToStockName("Acme Extra Ltd");
        rename.setRecordDate(LocalDate.of(2025, 4, 15));
        rename.setExDate(LocalDate.of(2025, 4, 15));
        corporateActionRepository.save(rename.getAsEntity());
    }

    /** By hand: BETA (the sheet's row 2) is new; ACME (row 3) is 0.05 from the trade a broker's file gave, so it waits. */
    @Test
    void importTemplate_whenATradeResemblesAnImportedOne_countsEachAndKeepsTheSpreadsheetsRow() {
        // Given
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).expectStatus().isEqualTo(200);
        byte[] sheet = upload(new Object[] {"BETA", 50.0, 3.0, "BUY", "2025-05-02"}, new Object[] {"ACME", 100.50, 10.0, "BUY", "2025-05-02"});

        // When
        importTemplate(sheet).expectStatus().isEqualTo(200)
                .expectBody().json("{\"recorded\": 1, \"alreadyRecorded\": 0, \"held\": 1}", JsonCompareMode.STRICT);

        // Then
        assertThat(heldOf(USER)).extracting(PendingTradeEntity::getFileRow).containsExactly(3);
        importTemplate(upload(new Object[] {"BETA", 50.0, 3.0, "BUY", "2025-05-02"})).expectStatus().isEqualTo(200)
                .expectBody().json("{\"recorded\": 0, \"alreadyRecorded\": 1, \"held\": 0}", JsonCompareMode.STRICT);
    }

    @Test
    void importTemplate_whenATradeIsRefused_givesItsRowAndTheTradesOwnReason() {
        // Given — ACME was renamed; it is the sheet's row 3
        recordAcmeRename();
        byte[] sheet = upload(new Object[] {"BETA", 50.0, 3.0, "BUY", "2025-05-02"}, new Object[] {"ACME", 100.50, 10.0, "BUY", "2025-05-02"});

        // When / Then
        importTemplate(sheet).expectStatus().isEqualTo(400).expectBody()
                .jsonPath("$.refusal.reason").isEqualTo("TRADE_REFUSED").jsonPath("$.refusal.row").isEqualTo(3)
                .jsonPath("$.refusal.trade.reason").isEqualTo("STOCK_RENAMED");
        assertThat(transactionsOf(USER)).isEmpty();
    }

    private ResponseSpec importTemplate(byte[] sheet) {
        return client.post().uri("/api/v1/me/portfolio/transactions/template-imports?quarter=Q1")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.ofWorkbook("trades.xlsx", sheet).parts()).exchange();
    }

    @Test
    void uploadTransactions_whenARowNamesARetiredCode_answers400NamingTheNewCode() {
        // Given (W-356b) -- ACME → ACMEX recorded
        recordAcmeRename();

        // When / Then
        uploadFile(upload(new Object[] {"ACME", 100.50, 10.0, "BUY", "2025-05-02"})).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").isEqualTo("Row 2: ACME was renamed ACMEX (ex-date 2025-04-15); enter the trade under ACMEX");
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenARowNamesARetiredCode_refusesTheFileAndRecordsNothing() {
        // Given (W-356b Q3a) -- ACME → ACMEX recorded, its ISIN still registered to ACME; BETA's row comes first
        recordAcmeRename();

        // When / Then -- the ACME row is the file's second, sheet row 17
        importFile(tradebook(beta("2025-05-02", "buy", 3, 50, "T1"), acme("2025-05-03", "buy", 10, 100.45, "T2")))
                .expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").isEqualTo("Row 17: ACME was renamed ACMEX (ex-date 2025-04-15); enter the trade under ACMEX");
        assertThat(transactionsOf(USER)).isEmpty();
    }

    /** The upload with its first row's exchange made LSE. */
    private static byte[] edited(byte[] sheet) {
        try (Workbook book = new XSSFWorkbook(new ByteArrayInputStream(sheet)); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            book.getSheet("Q1").getRow(1).getCell(3).setCellValue("LSE");
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void holdingsAndProfitAndLoss_whileATradeIsHeld_sayHowManyAreHeld() {
        // Given — none held, then one
        String[] routes = {"/api/v1/me/portfolio/stocks", "/api/v1/me/portfolio/mutual-funds", "/api/v1/me/portfolio/stocks/ACME"};
        enterByHand("ACME", "BUY", 10, 100.50, "2025-05-02");
        for (String route : routes) {
            assertThat(send("GET", USER, route, null).statusCode(200).header("X-Held-Trades")).as(route).isEqualTo("0");
        }
        importFile(tradebook(acme("2025-05-02", "buy", 10, 100.45, "T1"))).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 held"));

        // When / Then — every holding read names it, the lists keep their shape
        for (String route : routes) {
            assertThat(send("GET", USER, route, null).statusCode(200).header("X-Held-Trades")).as(route).isEqualTo("1");
        }
        Map<String, Object> inTheYear = Map.of("dateRange", Map.of("startDate", "2025-04-01", "endDate", "2026-03-31"));
        for (String route : new String[] {"/api/v1/me/portfolio/stocks/search", "/api/v1/me/portfolio/assets/search"}) {
            client.post().uri(route).header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(inTheYear).exchange().expectStatus().isEqualTo(200).expectHeader().valueEquals("X-Held-Trades", "1");
        }
        DocumentContext profitAndLoss = JsonPath.parse(send("GET", USER, "/api/v1/me/portfolio/profit-and-loss?financialYear=2025-2026", null)
                .statusCode(200).body());
        assertThat(profitAndLoss.read("$.heldTrades", Long.class)).isEqualTo(1L);
    }

    private ResponseSpec uploadFile(byte[] sheet) {
        return client.post().uri("/api/v1/me/portfolio/transactions/uploads?quarter=Q1")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.ofWorkbook("trades.xlsx", sheet).parts()).exchange();
    }

    /** The template upload's Q1 sheet: each row a stock, price, quantity, side and date, with Zerodha and the holder. */
    private static byte[] upload(Object[]... rows) {
        String[] header = {"EMAIL", "STOCK CODE", "STOCK NAME", "EXCHANGE NAME", "BROKER NAME", "ACCOUNT HOLDER",
            "ASSET TYPE", "PRICE", "QUANTITY", "TRANSACTION TYPE", "TRANSACTION DATE", "BROKER CHARGES", "MISC CHARGES"};
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            List.of("Q1", "Q2", "Q3", "Q4").forEach(book::createSheet);
            Sheet sheet = book.getSheet("Q1");
            Row top = sheet.createRow(0);
            for (int column = 0; column < header.length; column++) {
                top.createCell(column).setCellValue(header[column]);
            }
            CellStyle dateStyle = book.createCellStyle();
            dateStyle.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("yyyy-MM-dd"));
            for (int index = 0; index < rows.length; index++) {
                Object[] cells = rows[index];
                Row row = sheet.createRow(index + 1);
                row.createCell(0).setCellValue(USER);
                row.createCell(1).setCellValue((String) cells[0]);
                row.createCell(2).setCellValue(cells[0] + " Ltd");
                row.createCell(3).setCellValue("NSE");
                row.createCell(4).setCellValue("ZERODHA");
                row.createCell(5).setCellValue(HOLDER);
                row.createCell(6).setCellValue("EQUITY");
                row.createCell(7).setCellValue((Double) cells[1]);
                row.createCell(8).setCellValue((Double) cells[2]);
                row.createCell(9).setCellValue((String) cells[3]);
                row.createCell(10).setCellValue(Date.valueOf((String) cells[4]));
                row.getCell(10).setCellStyle(dateStyle);
                row.createCell(11).setCellValue(0.0);
                row.createCell(12).setCellValue(0.0);
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String enterByHand(String stockCode, String side, double quantity, double price, String date) {
        List<String> before = transactionsOf(USER).stream().map(TransactionEntity::getId).toList();
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(trade(stockCode, side, quantity, price, date)).exchange()
                .expectStatus().isEqualTo(200);
        return transactionsOf(USER).stream().map(TransactionEntity::getId).filter(id -> !before.contains(id)).findFirst().orElseThrow();
    }

    private Map<String, Object> trade(String stockCode, String side, double quantity, double price, String date) {
        Map<String, Object> trade = new HashMap<>();
        trade.put("stockCode", stockCode);
        trade.put("stockName", stockCode + " Ltd");
        trade.put("exchangeName", "NSE");
        trade.put("brokerName", "ZERODHA");
        trade.put("accountHolderId", holderId(USER, HOLDER));
        trade.put("assetType", "EQUITY");
        trade.put("transactionType", side);
        trade.put("quantity", quantity);
        trade.put("price", price);
        trade.put("transactionDate", date);
        return trade;
    }

    private ResponseSpec importFile(byte[] file) {
        return client.post().uri("/api/v1/me/portfolio/transactions/broker-imports")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", file).with("brokerName", "ZERODHA").with("accountHolderId", holderId(USER, HOLDER)).parts())
                .exchange();
    }

    private ResponseSpec answer(String email, String id, String answer) {
        String resolution = "SAME_TRADE".equals(answer) ? "SAME_TRADE" : "RECORD";
        return client.post().uri("/api/v1/me/portfolio/pending-trades/" + id + "/resolution")
                .header("Authorization", "Bearer " + generateToken(email)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", resolution)).exchange();
    }

    private Answer send(String method, String email, String path, String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(serverUrl + path))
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

        String body() {
            return response.body();
        }

        String header(String name) {
            return response.headers().firstValue(name).orElse(null);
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

    private List<PendingTradeEntity> heldOf(String email) {
        return pendingTradeRepository.findAll().stream()
                .filter(row -> email.equals(row.getEmail()) && row.getStatus() != PendingTradeStatus.RECORDED)
                .sorted(Comparator.comparing(PendingTradeEntity::getExecutedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(PendingTradeEntity::getFileRow, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    private List<TransactionEntity> transactionsOf(String email) {
        return transactionRepository.findAll().stream().filter(trade -> email.equals(trade.getEmail())).toList();
    }

    private List<AssetEntity> lotsOf(String email) {
        return portfolioRepository.findAll().stream().filter(lot -> email.equals(lot.getEmail()) && lot.getQuantity() > 0).toList();
    }
}
