package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.brokercharges.service.ChargeSeederService;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.test.CapitalGainsHarness;
import com.thiru.wealthlens.taxplanning.portfolio.CapitalGainsAdapter;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

/**
 * Tender events (W-540f): a sale inside a buyback's window pends and the owner answers with the accepted quantity; a trade that
 * offsets a pending row of the same key, same day, opposite side, equal quantity and price pends too. BAJAJ case B5 of
 * {@code plans/W-540.md}: window 6 – 20 Mar 2024, offer ₹10,000, BUY 1 at ₹8,339.05 on 21 Feb 2024.
 */
class TenderEventIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "tender@example.com";
    private static final String BAJAJ = "BAJAJ";
    private static final LocalDate WINDOW_OPENS = LocalDate.of(2024, 3, 6);
    private static final LocalDate WINDOW_SETTLES = LocalDate.of(2024, 3, 20);

    @Autowired
    private CorporateActionLegRepository corporateActionLegRepository;

    @Autowired
    private HoldingRebuildDryRun holdingRebuildDryRun;

    @Autowired
    private HoldingRebuild holdingRebuild;

    @Autowired
    private CapitalGainsAdapter capitalGainsAdapter;

    @Autowired
    private ChargeSeederService chargeSeederService;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins(BAJAJ, "OTHER");
    }

    @Test
    void tenderAccepted_recordsTheDisposalAndItsRealisedGain() {
        // Given — 1 BAJAJ bought at ₹8,339.05 on 21 Feb; a buyback window 6 – 20 Mar at ₹10,000; a sale of 1 on 19 Mar
        buy(1, 8339.05, "2024-02-21");
        buyback();
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2024-03-19").getStatusCode().value()).isEqualTo(200);
        assertThat(pending()).singleElement().satisfies(row -> assertThat(row.getReasonCode())
                .isEqualTo(PendingReasonCode.INSIDE_TENDER_WINDOW));

        // When — TENDER, accepted 1
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "1").getStatusCode().value()).isEqualTo(200);

        // Then — 0 held, one disposal on 20 Mar at ₹10,000 carrying BUYBACK, realised 10,000 − 8,339.05 = ₹1,660.95
        assertThat(lots()).isEmpty();
        TradeOutcomeEntity row = tradeOutcomeRepository.findByEmail(EMAIL).getFirst();
        assertMoney(10000, row.getSellPrice());
        assertThat(row.getSellDate()).isEqualTo(WINDOW_SETTLES);
        assertMoney(1660.95, row.getNetProfit());
        HoldingKey key = new HoldingKey(EMAIL, BAJAJ, BrokerName.ZERODHA, ownHolderId(EMAIL));
        var family = holdingRebuildDryRun.familyOf(EMAIL, key).orElseThrow();
        assertThat(family.notReplayed()).isEmpty();
        assertThat(family.hasV1OrFlowlessTrade()).isFalse();
        assertThat(family.replayed().rowsBySale()).containsKey(row.getSourceSellTransactionId());
        assertThat(family.differences()).isEmpty();
    }

    @Test
    void tenderAccepted_whenTheShippedCardsAreSeeded_chargesTheOrderFeeBesideTheSalesCharges() {
        // Given — W-212: the shipped cards, and a window that settles on 15 Jul 2026, inside Zerodha's current delivery card
        chargeSeederService.seed("integration-test");
        buyback();
        CorporateActionEntity action = corporateActionRepository.findAll().getFirst();
        action.setRecordDate(LocalDate.of(2026, 7, 1));
        action.setWindowOpens(LocalDate.of(2026, 7, 1));
        action.setWindowCloses(LocalDate.of(2026, 7, 8));
        action.setWindowSettles(LocalDate.of(2026, 7, 15));
        corporateActionRepository.save(action);
        buy(1, 8339.05, "2026-06-22");
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2026-07-10").getStatusCode().value()).isEqualTo(200);

        // When
        ResponseEntity<String> answered = resolve(pending().getFirst().getId(), "TENDER", "1");

        // Then — on the sale's outcome, where the tax side reads them: ₹20, and GST 18 % of 20 + 0.31 + 0.01 + 13
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        Map<String, Double> charges = tradeOutcomeRepository.findByEmail(EMAIL).getFirst().getSellChargeBreakup();
        assertThat(charges).containsOnlyKeys("BROKERAGE", "STT", "EXCHANGE_TXN", "SEBI_FEE", "IPFT", "DP", "GST");
        assertMoney(20.00, charges.get("BROKERAGE"));
        assertMoney(10.00, charges.get("STT"));
        assertMoney(13.00, charges.get("DP"));
        assertMoney(6.00, charges.get("GST"));
    }

    @Test
    void tender_whenOutcomePredatesTheDisposalFact_rebuildRestoresItAndTaxInputReceivesIt() {
        // Given — one accepted buyback, then an outcome as stored before V58
        buy(1, 8339.05, "2024-02-21");
        buyback();
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2024-03-19").getStatusCode().value()).isEqualTo(200);
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "1").getStatusCode().value()).isEqualTo(200);
        TradeOutcomeEntity old = tradeOutcomeRepository.findByEmail(EMAIL).getFirst();
        assertThat(old.getDisposalCorporateAction()).isEqualTo(CorporateActionType.BUYBACK);
        old.setDisposalCorporateAction(null);
        tradeOutcomeRepository.saveAndFlush(old);
        HoldingKey key = new HoldingKey(EMAIL, BAJAJ, BrokerName.ZERODHA, ownHolderId(EMAIL));
        assertThat(holdingRebuildDryRun.familyOf(EMAIL, key).orElseThrow().differences())
                .anySatisfy(difference -> assertThat(difference.field()).isEqualTo("disposalCorporateAction"));

        // When
        var result = holdingRebuild.rebuild(UserMail.from(EMAIL), key);

        // Then — the rebuild writes the fact and the engine receives the same open category
        assertThat(result.status().name()).isEqualTo("REBUILT");
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).singleElement().satisfies(row ->
                assertThat(row.getDisposalCorporateAction()).isEqualTo(CorporateActionType.BUYBACK));
        assertThat(capitalGainsAdapter.inputFor(EMAIL, new TradeHolder(ownHolderId(EMAIL)), TaxYearId.of(2023)).buckets())
                .singleElement().satisfies(bucket -> assertThat(bucket.facts().disposalAction()).contains("BUYBACK"));
        assertThat(holdingRebuild.rebuild(UserMail.from(EMAIL), key).status().name()).isEqualTo("UNCHANGED");
    }

    @Test
    void v65Fill_whenABuybackWasStoredWithoutItsAction_taxesItAsADividendAndACapitalLoss() throws IOException {
        // Given — 10 bought for ₹60,000 and tendered for ₹1,00,000, stored as before V58 and sold in TY 2025-26
        buy(10, 6000, "2024-02-21");
        buyback();
        assertThat(trade("SELL", BAJAJ, 10, 10000, "2024-03-19").getStatusCode().value()).isEqualTo(200);
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "10").getStatusCode().value()).isEqualTo(200);
        TradeOutcomeEntity old = tradeOutcomeRepository.findByEmail(EMAIL).getFirst();
        old.setDisposalCorporateAction(null);
        old.setSellDate(LocalDate.of(2025, 12, 20));
        tradeOutcomeRepository.saveAndFlush(old);
        assertThat(gain(taxInput2025())).isEqualTo(Money.of("40000"));
        String fill = new ClassPathResource("db/migration/portfolio/V65__buyback_outcome_disposal_action.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        // When — the fill runs twice
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        assertThat(jdbc.update(fill)).isEqualTo(1);
        assertThat(jdbc.update(fill)).isZero();

        // Then — the consideration is a dividend of ₹1,00,000, and the cost of ₹60,000 a capital loss
        CapitalGainsInput input = taxInput2025();
        assertThat(input.buckets()).singleElement()
                .satisfies(bucket -> assertThat(bucket.facts().disposalAction()).contains("BUYBACK"));
        assertThat(gain(input)).isEqualTo(Money.of("-60000"));
        assertThat(CapitalGainsHarness.otherSources(2025, input).total()).isEqualTo(Money.of("100000"));
    }

    private CapitalGainsInput taxInput2025() {
        return capitalGainsAdapter.inputFor(EMAIL, new TradeHolder(ownHolderId(EMAIL)), TaxYearId.of(2025));
    }

    private static Money gain(CapitalGainsInput input) {
        return ((CapitalGainsHead) CapitalGainsHarness.run(2025, input).value()).bucketOutcomes().getFirst().gain();
    }

    @Test
    void tenderNotAccepted_leavesTheLotAndRecordsNothing() {
        // Given — the same rows
        buy(1, 8339.05, "2024-02-21");
        buyback();
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2024-03-19").getStatusCode().value()).isEqualTo(200);

        // When — TENDER, accepted 0
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "0").getStatusCode().value()).isEqualTo(200);

        // Then — 1 held at ₹8,339.05 from 21 Feb; no realised P&L; no outcome row
        assertThat(lots()).singleElement().satisfies(lot -> {
            assertMoney(1, lot.getQuantity());
            assertMoney(8339.05, lot.getPrice());
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2024, 2, 21));
        });
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).isEmpty();
        assertThat(pending()).isEmpty();
    }

    @Test
    void tenderAccepted_whenAnsweredOnTheSaleAlone_closesItsPairAndRecordsTheSaleBehindIt() {
        // Given — W-540f3: a Fyers file with 2 bought on 21 Feb, the pair of 19 Mar (SELL 1 and BUY 1 at ₹10,000) and a market
        // sale of 1 on 2 Apr, which waits behind the pair
        buyback();
        importFyers(BrokerImportIntegrationTest.fyers(
                fyersRow("21 Feb 2024, 01:21:18 PM", "BUY", "2.00", "8,339.05", "16,678.10"),
                fyersRow("19 Mar 2024, 12:00:00 AM", "SELL", "1.00", "10,000.00", "10,000.00"),
                fyersRow("19 Mar 2024, 12:00:00 AM", "BUY", "1.00", "10,000.00", "10,000.00"),
                fyersRow("02 Apr 2024, 10:15:00 AM", "SELL", "1.00", "9,000.00", "9,000.00")));
        assertThat(pending()).extracting(PendingTradeEntity::getReasonCode).containsExactlyInAnyOrder(
                PendingReasonCode.INSIDE_TENDER_WINDOW, PendingReasonCode.OFFSETTING_PAIR, PendingReasonCode.WAITING_BEHIND);
        String saleId = pending().stream().filter(row -> row.getReasonCode() == PendingReasonCode.INSIDE_TENDER_WINDOW)
                .findFirst().orElseThrow().getId();

        // When — TENDER on the sale's own id, not its group's; accepted 1
        ResponseEntity<String> answered = resolve(saleId, "TENDER", "1");

        // Then — the pair's buy is no trade, the later sale is recorded and nothing waits:
        // 10,000 − 8,339.05 = ₹1,660.95 on 20 Mar and 9,000 − 8,339.05 = ₹660.95 on 2 Apr
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        assertThat(answered.getBody()).contains("\"releasedCount\":1");
        assertThat(pendingTradeRepository.findAll()).extracting(PendingTradeEntity::getStatus).containsExactlyInAnyOrder(
                PendingTradeStatus.RECORDED, PendingTradeStatus.NOT_A_TRADE, PendingTradeStatus.RECORDED);
        assertThat(lots()).isEmpty();
        List<TradeOutcomeEntity> outcomes = tradeOutcomeRepository.findByEmail(EMAIL).stream()
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate)).toList();
        assertThat(outcomes).extracting(TradeOutcomeEntity::getSellDate)
                .containsExactly(WINDOW_SETTLES, LocalDate.of(2024, 4, 2));
        assertMoney(1660.95, outcomes.getFirst().getNetProfit());
        assertMoney(660.95, outcomes.getLast().getNetProfit());
    }

    private static String[] fyersRow(String dateTime, String side, String quantity, String price, String total) {
        return new String[] {BAJAJ, BAJAJ, dateTime, side, "Delivery", quantity, price, total, "Equity", "=\"1\"", "=\"1\""};
    }

    private void importFyers(byte[] file) {
        given().header("Authorization", "Bearer " + generateToken("tender-admin@example.com", "SUPER_USER"))
                .contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(Map.of("kind", "BROKER_SYMBOL", "brokerName", "FYERS", "value", BAJAJ,
                        "stockCode", BAJAJ))))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
        assertThat(call(HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts", Map.of("brokerName", "FYERS",
                "accountHolderId", ownHolderId(EMAIL), "startsOn", "2023-04-01")).getStatusCode().value()).isEqualTo(200);
        given().header("Authorization", "Bearer " + generateToken(EMAIL)).multiPart("file", "tradebook.csv", file)
                .multiPart("brokerName", "FYERS").multiPart("accountHolderId", ownHolderId(EMAIL))
                .multiPart("exchangeName", "NSE").post("/api/v1/me/portfolio/transactions/broker-imports").then().statusCode(200);
    }

    @Test
    void marketBuyInsideTheWindow_recordsAtOnce() {
        // Given — a buyback window; a BUY inside it
        buyback();

        // When — BUY 2 on 8 Mar at a market price (T2: a buy never pends here)
        ResponseEntity<String> bought = trade("BUY", BAJAJ, 2, 9000, "2024-03-08");

        // Then — recorded at once, nothing pending
        assertThat(bought.getStatusCode().value()).isEqualTo(200);
        assertThat(pending()).isEmpty();
        assertThat(lots()).singleElement().extracting(AssetEntity::getQuantity).isEqualTo(2.0);
    }

    @Test
    void offsettingPairOutsideAWindow_pendsTheSecondAndRecordsBothOnRecord() {
        // Given — no action; BUY 5 and SELL 5 of OTHER at the same price on one day
        buyback();
        assertThat(trade("BUY", "OTHER", 5, 100, "2024-05-02").getStatusCode().value()).isEqualTo(200);
        assertThat(trade("SELL", "OTHER", 5, 100, "2024-05-02").getStatusCode().value()).isEqualTo(200);

        // Then — the second pends as OFFSETTING_PAIR
        assertThat(pending()).singleElement().satisfies(row -> assertThat(row.getReasonCode())
                .isEqualTo(PendingReasonCode.OFFSETTING_PAIR));

        // When — RECORD
        assertThat(resolve(pending().getFirst().getId(), "RECORD", null).getStatusCode().value()).isEqualTo(200);

        // Then — both recorded, nothing held
        assertThat(pending()).isEmpty();
        assertThat(lots()).isEmpty();
    }

    @Test
    void tender_whenAcceptedExceedsTheTender_isRefused() {
        // Given — a tendered sale of 1
        buy(1, 8339.05, "2024-02-21");
        buyback();
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2024-03-19").getStatusCode().value()).isEqualTo(200);

        // When / Then — accepted 2 is refused, nothing changes
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "2").getStatusCode().value()).isEqualTo(400);
        assertThat(pending()).singleElement().satisfies(row -> assertThat(row.getStatus()).isEqualTo(PendingTradeStatus.PENDING));
    }

    @Test
    void tender_whenTheBuybackHasNoOfferPrice_isRefused() {
        // Given — a buyback window with no CASH_PER_UNIT leg and no actionPrice
        buybackWithoutPrice();
        buy(1, 8339.05, "2024-02-21");
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2024-03-19").getStatusCode().value()).isEqualTo(200);

        // When / Then — TENDER is refused; the row stays pending
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "1").getStatusCode().value()).isEqualTo(400);
        assertThat(pending()).singleElement().satisfies(row -> assertThat(row.getStatus()).isEqualTo(PendingTradeStatus.PENDING));
    }

    @Test
    void reimportAfterAnAnswer_recordsAndPendsNothingTwice() {
        // Given — W-585 test 1: a tendered sale answered accepted 1, sent with an idempotency key
        buy(1, 8339.05, "2024-02-21");
        buyback();
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2024-03-19", "tender-reimport-1").getStatusCode().value()).isEqualTo(200);
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "1").getStatusCode().value()).isEqualTo(200);
        int outcomes = tradeOutcomeRepository.findByEmail(EMAIL).size();

        // When — the same row, same key, is sent again
        ResponseEntity<String> repeat = trade("SELL", BAJAJ, 1, 10000, "2024-03-19", "tender-reimport-1");

        // Then — 200 REPLAYED_MESSAGE (never 500); still one transaction and one pending row for that key
        assertThat(repeat.getStatusCode().value()).as(repeat.getBody()).isEqualTo(200);
        assertThat(repeat.getBody()).isEqualTo("Transaction already recorded; this submission was a repeat and changed nothing");
        assertThat(pending()).isEmpty();
        assertThat(pendingForKey("tender-reimport-1")).hasSize(1);
        assertThat(transactionsForKey("tender-reimport-1")).hasSize(1);
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).hasSize(outcomes);
        assertThat(lots()).isEmpty();
    }

    @Test
    void tenderResentByHand_whenAnsweredZeroAccepted_answersAlreadyAnsweredWithNoTransaction() {
        // Given — W-585 test 2: tender answered accepted 0 (NOT_A_TRADE)
        buy(1, 8339.05, "2024-02-21");
        buyback();
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2024-03-19", "tender-zero-1").getStatusCode().value()).isEqualTo(200);
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "0").getStatusCode().value()).isEqualTo(200);

        // When — sent again with the same key
        ResponseEntity<String> repeat = trade("SELL", BAJAJ, 1, 10000, "2024-03-19", "tender-zero-1");

        // Then — 200, answered before (never "already recorded": nothing was); no sell transaction; one pending row
        assertThat(repeat.getStatusCode().value()).as(repeat.getBody()).isEqualTo(200);
        assertThat(repeat.getBody()).isEqualTo(
                "Already held for your answer, or answered as a trade already recorded (GET /api/v1/me/portfolio/pending-trades)");
        assertThat(transactionsForKey("tender-zero-1")).isEmpty();
        assertThat(pendingForKey("tender-zero-1")).hasSize(1);
    }

    @Test
    void tenderResentByHand_whenStillPending_answersHeldNamingFirstRow() {
        // Given — W-585 test 3: held inside tender window, not yet answered
        buy(1, 8339.05, "2024-02-21");
        buyback();
        assertThat(trade("SELL", BAJAJ, 1, 10000, "2024-03-19", "tender-waiting-1").getStatusCode().value()).isEqualTo(200);
        String firstId = pending().getFirst().getId();

        // When — sent again before answering
        ResponseEntity<String> repeat = trade("SELL", BAJAJ, 1, 10000, "2024-03-19", "tender-waiting-1");

        // Then — 200 "Held for your answer..." naming the first row's id; still one pending row
        assertThat(repeat.getStatusCode().value()).as(repeat.getBody()).isEqualTo(200);
        assertThat(repeat.getBody()).startsWith("Held for your answer, not recorded:")
                .contains("/api/v1/me/portfolio/pending-trades/" + firstId + "/resolution");
        assertThat(pendingForKey("tender-waiting-1")).hasSize(1);
    }

    @Test
    void tenderReuploaded_whenAnsweredTender_countsAsRepeatWithNo500() {
        // Given — W-585 test 4: upload holds the tender row; owner answers TENDER accepted 1
        buy(1, 8339.05, "2024-02-21");
        buyback();
        byte[] sheet = uploadSheet(new Object[] {BAJAJ, 10000.0, 1.0, "SELL", "2024-03-19"});
        String first = uploadFile(sheet);
        assertThat(first).contains("1 held");
        assertThat(resolve(pending().getFirst().getId(), "TENDER", "1").getStatusCode().value()).isEqualTo(200);

        // When — the same file is uploaded again
        String second = uploadFile(sheet);

        // Then — 200 and counted as a repeat; still one disposal and nothing pending
        assertThat(second).contains("0 recorded, 1 already recorded by an earlier upload");
        assertThat(pending()).isEmpty();
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).hasSize(1);
    }

    @Test
    void saleWithFreshKeyOutsideAnyWindow_recordsAsToday() {
        // Given — W-585 test 5: unseen key outside any window
        buy(1, 8339.05, "2024-02-21");

        // When
        ResponseEntity<String> sold = trade("SELL", BAJAJ, 1, 9000, "2024-03-19", "fresh-sale-key-1");

        // Then
        assertThat(sold.getStatusCode().value()).as(sold.getBody()).isEqualTo(200);
        assertThat(transactionsForKey("fresh-sale-key-1")).hasSize(1);
        assertThat(pending()).isEmpty();
        assertThat(lots()).isEmpty();
    }

    @Test
    void saleInsideNoWindow_recordsAsBefore() {
        // Given — no action
        buy(1, 8339.05, "2024-02-21");

        // When — a sale
        ResponseEntity<String> sold = trade("SELL", BAJAJ, 1, 9000, "2024-03-19");

        // Then — recorded at once, nothing pending
        assertThat(sold.getStatusCode().value()).isEqualTo(200);
        assertThat(pending()).isEmpty();
        assertThat(lots()).isEmpty();
    }

    private void buyback() {
        buyback(true);
    }

    private void buybackWithoutPrice() {
        buyback(false);
    }

    private void buyback(boolean withOfferPrice) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode(BAJAJ);
        action.setStockName("Bajaj");
        action.setType(CorporateActionType.BUYBACK);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(WINDOW_OPENS);
        action.setWindowOpens(WINDOW_OPENS);
        action.setWindowCloses(LocalDate.of(2024, 3, 13));
        action.setWindowSettles(WINDOW_SETTLES);
        action.setPriority(1);
        corporateActionRepository.save(action);

        if (!withOfferPrice) {
            return;
        }
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setCorporateActionId(action.getId());
        leg.setLegIndex(0);
        leg.setKind(CorporateActionLegKind.CASH_PER_UNIT);
        leg.setCashPerUnit(new BigDecimal("10000"));
        corporateActionLegRepository.save(leg);
    }

    private ResponseEntity<String> buy(double quantity, double price, String date) {
        return trade("BUY", BAJAJ, quantity, price, date);
    }

    private ResponseEntity<String> resolve(String id, String resolution, String acceptedQuantity) {
        Map<String, Object> body = new HashMap<>();
        body.put("resolution", resolution);
        if (acceptedQuantity != null) {
            body.put("acceptedQuantity", Double.parseDouble(acceptedQuantity));
        }
        return call(HttpMethod.POST, "/api/v1/me/portfolio/pending-trades/" + id + "/resolution", body);
    }

    private ResponseEntity<String> trade(String side, String stockCode, double quantity, double price, String date) {
        return trade(side, stockCode, quantity, price, date, null);
    }

    private ResponseEntity<String> trade(String side, String stockCode, double quantity, double price, String date,
                                         String idempotencyKey) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(EMAIL));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        if (idempotencyKey != null) {
            body.put("idempotencyKey", idempotencyKey);
        }
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", body);
    }

    private ResponseEntity<String> call(HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL));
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

    private List<PendingTradeEntity> pending() {
        return pendingTradeRepository.findAll().stream()
                .filter(row -> EMAIL.equals(row.getEmail()) && row.getStatus() == PendingTradeStatus.PENDING).toList();
    }

    private List<PendingTradeEntity> pendingForKey(String idempotencyKey) {
        return pendingTradeRepository.findAll().stream()
                .filter(row -> EMAIL.equals(row.getEmail()) && idempotencyKey.equals(row.getIdempotencyKey())).toList();
    }

    private List<com.thiru.wealthlens.portfolio.entity.TransactionEntity> transactionsForKey(String idempotencyKey) {
        return transactionRepository.findByEmail(EMAIL).stream()
                .filter(txn -> idempotencyKey.equals(txn.getIdempotencyKey())).toList();
    }

    private String uploadFile(byte[] sheet) {
        return given().header("Authorization", "Bearer " + generateToken(EMAIL))
                .multiPart("file", "tender.xlsx", sheet,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .post("/api/v1/me/portfolio/transactions/uploads?quarter=Q1")
                .then().statusCode(200).extract().asString();
    }

    private byte[] uploadSheet(Object[]... rows) {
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
                row.createCell(0).setCellValue(EMAIL);
                row.createCell(1).setCellValue((String) cells[0]);
                row.createCell(2).setCellValue(cells[0] + " Ltd");
                row.createCell(3).setCellValue("NSE");
                row.createCell(4).setCellValue("ZERODHA");
                row.createCell(5).setCellValue("Self");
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

    private List<AssetEntity> lots() {
        return portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> lot.getQuantity() != 0).toList();
    }
}
