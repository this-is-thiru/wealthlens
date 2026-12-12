package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.brokercharges.service.ChargeSeederService;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.dto.TransactionResponse;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.shared.util.transaction.ExcelHeaders;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import io.restassured.RestAssured;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

/**
 * W-264a's scenarios: the portfolio module driven through its HTTP API, each expected answer worked by hand
 * from the scenario's own inputs before the run (D-535 C1a, C2a). Only scenarios whose expected answer the
 * code already gives are kept here; each one that exposed a gap is quoted in the audit report instead.
 */
class PortfolioGapAuditIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY", "TCS", "OTHERFUND");
    }

    private static final String OWNER = "audit-owner@example.com";
    private static final String OTHER = "audit-other@example.com";
    private static final String STOCK = "INFY";
    private static final LocalDate JAN_5 = LocalDate.of(2026, 1, 5);
    private static final LocalDate FEB_5 = LocalDate.of(2026, 2, 5);
    private static final LocalDate MAR_5 = LocalDate.of(2026, 3, 5);

    private final RestTemplate rest = lenientRestTemplate();

    @Autowired
    private ChargeSeederService chargeSeederService;

    @Test
    void addTransactionV2_whenSellTakesFifoAcrossTwoLots_leavesTheLaterLotPartlyHeld() {
        // Given — buy 10 @ 100 on 5 Jan, 10 @ 120 on 5 Feb
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 120.0, FEB_5));

        // When — sell 15 @ 150 on 5 Mar: FIFO takes all 10 of January, then 5 of February
        ResponseEntity<String> sold = postV2(OWNER, trade(TransactionType.SELL, 15.0, 150.0, MAR_5));

        // Then — one lot left: 5 @ 120 dated 5 Feb; the January lot is gone
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        List<AssetEntity> lots = lotsOf(OWNER);
        assertEquals(1, lots.size());
        assertEquals(FEB_5, lots.getFirst().getTransactionDate());
        assertThat(lots.getFirst().getQuantity()).isEqualTo(5.0);
        MoneyAssert.assertMoney(120.0, lots.getFirst().getPrice());
    }

    @Test
    void getAllStocks_afterAFifoSale_showsTheRemainingQuantityAtItsOwnPrice() {
        // Given — the same three trades: 5 left, all from the ₹120 lot
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 120.0, FEB_5));
        postV2(OWNER, trade(TransactionType.SELL, 15.0, 150.0, MAR_5));

        // When
        AssetResponse[] rows = get(OWNER, "/api/v1/me/portfolio/stocks", AssetResponse[].class).getBody();

        // Then — one row: quantity 5, average price 5 × 120 / 5 = ₹120
        assertEquals(1, rows.length);
        assertThat(rows[0].getQuantity()).isEqualTo(5.0);
        MoneyAssert.assertMoney(120.0, rows[0].getPrice());
    }

    @Test
    void addTransactionV2_whenSaleIsDatedBeforeTheOnlyLot_answers400AndChangesNothing() {
        // Given — the only lot is bought 5 Feb
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, FEB_5));

        // When — a sale dated 5 Jan, before it
        ResponseEntity<String> sold = postV2(OWNER, trade(TransactionType.SELL, 5.0, 150.0, JAN_5));

        // Then — no lot is eligible on 5 Jan, so 400; the lot keeps 10
        assertEquals(400, sold.getStatusCode().value(), sold.getBody());
        assertThat(lotsOf(OWNER).getFirst().getQuantity()).isEqualTo(10.0);
    }

    @Test
    void addTransactionV2_whenSellingMoreThanHeld_answers400AndChangesNothing() {
        // Given
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));

        // When — 11 asked of 10 held
        ResponseEntity<String> sold = postV2(OWNER, trade(TransactionType.SELL, 11.0, 150.0, FEB_5));

        // Then
        assertEquals(400, sold.getStatusCode().value(), sold.getBody());
        assertThat(lotsOf(OWNER).getFirst().getQuantity()).isEqualTo(10.0);
    }

    @Test
    void addTransactionV2_whenTheSameTradeIsPostedTwiceWithinTheWindow_appliesItOnce() {
        // Given
        Map<String, Object> buy = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        postV2(OWNER, buy);

        // When — the same body again, seconds later, with no idempotency key
        ResponseEntity<String> retry = postV2(OWNER, buy);

        // Then — treated as a retry: one transaction, one lot of 10
        assertEquals(200, retry.getStatusCode().value());
        assertTrue(retry.getBody().contains("repeat"), retry.getBody());
        assertEquals(1, transactionsOf(OWNER).size());
        assertThat(lotsOf(OWNER).getFirst().getQuantity()).isEqualTo(10.0);
    }

    @Test
    void uploadTransactions_whenTheFileIsNotAWorkbook_answers400() {
        // When
        ResponseEntity<String> uploaded = upload(OWNER, "not a workbook".getBytes(), "Q1");

        // Then
        assertEquals(400, uploaded.getStatusCode().value(), uploaded.getBody());
    }

    @Test
    void getAllStocks_whenTheTokenIsAnotherUsers_isRefused() {
        // Given — OTHER holds a lot
        postV2(OTHER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));

        // When — OWNER's token on the admin route that names OTHER (since W-358c1 a user's own route names nobody, D-855)
        ResponseEntity<String> answer = rest.exchange(URI.create(url("/api/v1/admin/portfolio/users/" + OTHER + "/stocks")),
                HttpMethod.GET, new HttpEntity<>(headers(OWNER)), String.class);

        // Then — refused (401 or 403), nothing of OTHER's shown
        assertTrue(answer.getStatusCode().value() == 401 || answer.getStatusCode().value() == 403,
                () -> answer.getStatusCode() + " " + answer.getBody());
    }

    @Test
    void getUserTransaction_afterThreeTrades_listsEachOnceForTheCallerOnly() {
        // Given — buy, buy, sell for OWNER; one buy for OTHER
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 120.0, FEB_5));
        postV2(OWNER, trade(TransactionType.SELL, 15.0, 150.0, MAR_5));
        postV2(OTHER, trade(TransactionType.BUY, 7.0, 100.0, JAN_5));

        // When
        List<TransactionResponse> listed = get(OWNER, "/api/v1/me/portfolio/transactions", TransactionsPage.class).getBody().content();

        // Then — three rows, three distinct ids, all OWNER's
        assertEquals(3, listed.size());
        assertEquals(3, listed.stream().map(TransactionResponse::getTransactionId).distinct().count());
        assertTrue(listed.stream().allMatch(row -> OWNER.equals(row.getEmail())));
    }

    @Test
    void downloadPortfolio_whenAssetsAreAsked_matchesTheHoldingsView() throws IOException {
        // Given — 5 left at ₹120 after the FIFO sale
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 120.0, FEB_5));
        postV2(OWNER, trade(TransactionType.SELL, 15.0, 150.0, MAR_5));

        // When
        ResponseEntity<byte[]> file = rest.exchange(URI.create(url("/api/v1/me/portfolio/stocks/download")),
                HttpMethod.POST, new HttpEntity<>(Map.of("entityName", "assets"), headers(OWNER)), byte[].class);

        // Then — one data row whose QUANTITY is 5, as /stocks says
        assertEquals(200, file.getStatusCode().value());
        try (Workbook book = new XSSFWorkbook(new ByteArrayInputStream(file.getBody()))) {
            Sheet sheet = book.getSheetAt(0);
            assertEquals(1, sheet.getLastRowNum());
            int quantityColumn = columnOf(sheet.getRow(0), ExcelHeaders.QUANTITY);
            assertThat(sheet.getRow(1).getCell(quantityColumn).getNumericCellValue()).isEqualTo(5.0);
        }
    }

    @Test
    void downloadPortfolio_whenAColumnIsUnknown_answers400() {
        // When
        ResponseEntity<String> answer = post(OWNER, "/api/v1/me/portfolio/stocks/download",
                Map.of("entityName", "assets", "selectedColumns", List.of("quantity", "notAColumn")));

        // Then
        assertEquals(400, answer.getStatusCode().value(), answer.getBody());
    }

    @Test
    void addTransactionV2_whenTheSameTradeComesAfterTheWindow_appliesBoth() {
        // Given — a buy of 10 recorded two minutes ago (the window is 60 s)
        Map<String, Object> buy = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        postV2(OWNER, buy);
        TransactionEntity first = transactionsOf(OWNER).getFirst();
        first.setSubmittedAt(first.getSubmittedAt().minusMinutes(2));
        saveTransaction(first);

        // When — the same body again
        postV2(OWNER, buy);

        // Then — a second real trade: two transactions, 20 held
        assertEquals(2, transactionsOf(OWNER).size());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(20.0);
    }

    @Test
    void addTransactionV2_whenTwoTradesDifferOnlyInPrice_appliesBoth() {
        // Given
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));

        // When — the same trade at ₹101, within the window
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 101.0, JAN_5));

        // Then — not a retry: 20 held
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(20.0);
    }

    @Test
    void addTransactionV2_whenTwoTradesDifferOnlyInSegment_appliesBoth() {
        // Given
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        Map<String, Object> intraday = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        intraday.put("segment", "INTRADAY");

        // When — the same trade as intraday, within the window
        postV2(OWNER, intraday);

        // Then — not a retry: two transactions
        assertEquals(2, transactionsOf(OWNER).size());
    }

    @Test
    void addTransactionV2_whenASaleNamesNoHolder_sellsTheLoginsOwnLots() {
        // Given — 10 held by the Spouse, bought first, and 10 by a trade naming no holder (W-468; W-502a: that is the login's own)
        Map<String, Object> spouse = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        spouse.put("accountHolderId", holderId(OWNER, "Spouse"));
        postV2(OWNER, spouse);
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 120.0, FEB_5));

        // When
        ResponseEntity<String> sold = postV2(OWNER, trade(TransactionType.SELL, 5.0, 150.0, MAR_5));

        // Then — 5 of the own lot sold, though the Spouse's is older; the Spouse's 10 untouched
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        assertThat(lotsOf(OWNER).stream().filter(lot -> ownHolderId(OWNER).equals(lot.getAccountHolderId()))
                .mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(5.0);
        assertThat(lotsOf(OWNER).stream().filter(lot -> holderId(OWNER, "Spouse").equals(lot.getAccountHolderId()))
                .mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(10.0);
    }

    @Test
    void addTransactionV2_whenIdempotencyKeysDecide_appliesOncePerKey() {
        // Given — identical trades under keys k1, k1, k2
        Map<String, Object> first = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        first.put("idempotencyKey", "k1");
        Map<String, Object> second = new HashMap<>(first);
        second.put("idempotencyKey", "k2");

        // When
        postV2(OWNER, first);
        postV2(OWNER, first);
        postV2(OWNER, second);

        // Then — k1 once, k2 once: 20 held
        assertEquals(2, transactionsOf(OWNER).size());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(20.0);
    }

    @Test
    void addTransactionV2_whenAnotherUserUsedTheKey_recordsThisUsersTradeAndItsRetryOnce() {
        // Given — OWNER's trade under k1 (W-385c: the key is unique per user, as every lookup is)
        Map<String, Object> owners = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        owners.put("idempotencyKey", "k1");
        postV2(OWNER, owners);
        Map<String, Object> others = trade(TransactionType.BUY, 7.0, 100.0, JAN_5);
        others.put("idempotencyKey", "k1");

        // When — OTHER sends k1, then retries it
        ResponseEntity<String> first = postV2(OTHER, others);
        ResponseEntity<String> retry = postV2(OTHER, others);

        // Then — OTHER's trade recorded once; OWNER's untouched
        assertEquals(200, first.getStatusCode().value(), first.getBody());
        assertEquals(200, retry.getStatusCode().value(), retry.getBody());
        assertEquals(1, transactionsOf(OTHER).size());
        assertThat(lotsOf(OTHER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(7.0);
        assertEquals(1, transactionsOf(OWNER).size());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(10.0);
    }

    @Test
    void addTransactionV2_whenTheBodySendsOrderExecutionTimestamp_expected400NamingIt() {
        // Given — the field W-385c removed
        Map<String, Object> body = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        body.put("orderExecutionTimestamp", 1736058600000L);

        // When
        ResponseEntity<String> response = postV2(OWNER, body);

        // Then
        assertEquals(400, response.getStatusCode().value(), response.getBody());
        assertTrue(response.getBody().contains("orderExecutionTimestamp"), response.getBody());
        assertEquals(0, transactionsOf(OWNER).size());
    }

    @Test
    void clearAll_whenTwoUsersHoldRecords_clearsOnlyTheCallers() {
        // Given
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        postV2(OTHER, trade(TransactionType.BUY, 7.0, 100.0, JAN_5));

        // When
        ResponseEntity<String> cleared = rest.exchange(URI.create(url("/api/v1/me/portfolio")), HttpMethod.DELETE, new HttpEntity<>(headers(OWNER)),
                String.class);

        // Then — OWNER has nothing; OTHER keeps the lot of 7 and its transaction
        assertEquals(200, cleared.getStatusCode().value(), cleared.getBody());
        assertEquals(0, lotsOf(OWNER).size());
        assertEquals(0, transactionsOf(OWNER).size());
        assertThat(lotsOf(OTHER).getFirst().getQuantity()).isEqualTo(7.0);
        assertEquals(1, transactionsOf(OTHER).size());
    }

    @Test
    void addTransactionV2_whenTheBodyIsMalformed_answers400() {
        // Given — not JSON, a quantity that is not a number, a transaction type that does not exist
        Map<String, Object> wordQuantity = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        wordQuantity.put("quantity", "ten");
        Map<String, Object> unknownType = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        unknownType.put("transactionType", "HOLD");

        // When
        int notJson = post(OWNER, "/api/v1/me/portfolio/transaction/v2", "{not json").getStatusCode().value();
        int word = postV2(OWNER, wordQuantity).getStatusCode().value();
        int unknown = postV2(OWNER, unknownType).getStatusCode().value();

        // Then
        assertEquals(List.of(400, 400, 400), List.of(notJson, word, unknown));
    }

    @Test
    void getStockQuantity_whenNothingIsHeld_answers400() {
        // When
        ResponseEntity<String> answer = get(OWNER, "/api/v1/me/portfolio/stocks/NOPE", String.class);

        // Then
        assertEquals(400, answer.getStatusCode().value(), answer.getBody());
    }

    @Test
    void searchAssets_whenAFilterNamesAFieldNotAllowed_answers400() {
        // When
        ResponseEntity<String> answer = post(OWNER, "/api/v1/me/portfolio/assets/search",
                Map.of("queryFilters", List.of(Map.of("filterKey", "password", "operation", "EQUALS", "value", "x"))));

        // Then
        assertEquals(400, answer.getStatusCode().value(), answer.getBody());
    }

    @Test
    void uploadTransactions_whenTheQuarterIsMissingOrUnknown_answers400() {
        // When
        int unknown = upload(OWNER, "x".getBytes(), "Q5").getStatusCode().value();
        HttpHeaders headers = headers(OWNER);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource("x".getBytes()) {
            @Override
            public String getFilename() {
                return "trades.xlsx";
            }
        });
        int missing = rest.exchange(URI.create(url("/api/v1/me/portfolio/transactions/uploads")), HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class).getStatusCode().value();

        // Then
        assertEquals(List.of(400, 400), List.of(unknown, missing));
    }

    @Test
    void redrive_whenAnItemFailsAfterItsTransactionIsRecorded_leavesNoTransactionForIt() {
        // Given — a stored temporary sale of a stock not held (PS-6)
        TransactionEntity temp = new TransactionEntity();
        temp.setEmail(OWNER);
        temp.setAccountHolderId(ownHolderId(OWNER));
        temp.setStockCode(STOCK);
        temp.setBrokerName(BrokerName.ZERODHA);
        temp.setTransactionType(TransactionType.SELL);
        temp.setStatus(TransactionStatus.TEMPORARY);
        temp.setAssetRequest(asRequest(trade(TransactionType.SELL, 5.0, 150.0, JAN_5)));
        savePendingTemporary(temp);

        // When
        ResponseEntity<String> redriven = post(OWNER, "/api/v1/me/portfolio/temporary-transactions/redrive", null);

        // Then — the item failed, and the only pending trade is still the temporary one, as it was: the refused item's
        // transaction rolled back its recorded sale (W-470 R1a; W-540b1)
        assertTrue(redriven.getBody().contains("Failed: 1"), redriven.getBody());
        assertEquals(0, transactionsOf(OWNER).size(), () -> "transactions: " + transactionsOf(OWNER));
        var left = pendingTradeRepository.findById(temp.getId()).orElseThrow();
        assertEquals(temp.getId(), left.getId());
        assertEquals(com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus.PENDING, left.getStatus());
        assertTrue(left.getAssetRequest() != null, "the stored request is kept for the next redrive");
    }

    @Test
    void redrive_whenOneItemFailsBesideOneThatSucceeds_keepsTheSuccess() {
        // Given — a stored temporary buy of 10 (good) and a stored temporary sale of a stock not held (fails)
        TransactionEntity good = new TransactionEntity();
        good.setEmail(OWNER);
        good.setAccountHolderId(ownHolderId(OWNER));
        good.setStockCode(STOCK);
        good.setBrokerName(BrokerName.ZERODHA);
        good.setTransactionType(TransactionType.BUY);
        good.setStatus(TransactionStatus.TEMPORARY);
        good.setAssetRequest(asRequest(trade(TransactionType.BUY, 10.0, 100.0, JAN_5)));
        savePendingTemporary(good);
        TransactionEntity bad = new TransactionEntity();
        bad.setEmail(OWNER);
        bad.setAccountHolderId(ownHolderId(OWNER));
        bad.setStockCode("TCS");
        bad.setBrokerName(BrokerName.ZERODHA);
        bad.setTransactionType(TransactionType.SELL);
        bad.setStatus(TransactionStatus.TEMPORARY);
        Map<String, Object> sale = trade(TransactionType.SELL, 5.0, 150.0, FEB_5);
        sale.put("stockCode", "TCS");
        bad.setAssetRequest(asRequest(sale));
        savePendingTemporary(bad);

        // When
        ResponseEntity<String> redriven = post(OWNER, "/api/v1/me/portfolio/temporary-transactions/redrive", null);

        // Then — reported as one succeeded, one failed; the buy's 10 are held, recorded as a row naming its temporary, which
        // is gone; the sale's temporary stays (W-470, W-540b1)
        assertTrue(redriven.getBody().contains("Succeeded: 1") && redriven.getBody().contains("Failed: 1"),
                redriven.getBody());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).as(() -> redriven.getBody() + " lots: " + lotsOf(OWNER)).isEqualTo(10.0);
        assertTrue(pendingTradeRepository.findById(good.getId()).isEmpty(), "the buy's temporary is removed");
        assertEquals(1, transactionsOf(OWNER).stream().filter(row -> good.getId().equals(row.getSourceTempTransactionId())).count());
        assertEquals(com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus.PENDING,
                pendingTradeRepository.findById(bad.getId()).orElseThrow().getStatus());
    }

    @Test
    void update_whenAnOrdinaryUserCallsIt_leavesOtherUsersRecordsAlone() {
        // Given — OTHER's lot stored with no asset type (W-268, G-11)
        postV2(OTHER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        AssetEntity lot = lotsOf(OTHER).getFirst();
        lot.setAssetType(null);
        saveAsset(lot);

        // When — OWNER, an ordinary user, calls the former backfill on OWNER's own path
        ResponseEntity<String> answer = post(OWNER, "/api/v1/me/portfolio/update", null);

        // Then — no such route, and OTHER's lot is not rewritten
        assertEquals(404, answer.getStatusCode().value(), answer.getBody());
        assertEquals(null, lotsOf(OTHER).getFirst().getAssetType());
    }

    @Test
    void allTransactions_whenAnotherUserHasTraded_listsOnlyTheCallersOwn() {
        // Given — one trade each (W-268, G-12)
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        postV2(OTHER, trade(TransactionType.BUY, 7.0, 100.0, JAN_5));

        // When
        List<TransactionResponse> listed = get(OWNER, "/api/v1/me/portfolio/transactions", TransactionsPage.class).getBody().content();

        // Then — OWNER's one trade, none of OTHER's
        assertEquals(1, listed.size());
        assertEquals(OWNER, listed.getFirst().getEmail());
    }

    @Test
    void addTransactionV2_whenTenBuysArriveTogether_holdsEveryUnit() throws InterruptedException {
        // Given — ten V2 buys of 1, 2, … 10 units on ten different days in January, posted at once: 55 units
        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Callable<Integer>> buys = IntStream.rangeClosed(1, 10)
                .mapToObj(units -> (Callable<Integer>) () -> postV2(OWNER,
                        trade(TransactionType.BUY, units, 100.0, JAN_5.plusDays(units))).getStatusCode().value())
                .toList();

        // When
        List<Integer> statuses = pool.invokeAll(buys).stream().map(PortfolioGapAuditIntegrationTest::done).toList();
        pool.shutdown();

        // Then
        assertEquals(List.of(200, 200, 200, 200, 200, 200, 200, 200, 200, 200), statuses);
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(55.0);
    }

    private static Integer done(Future<Integer> status) {
        try {
            return status.get();
        } catch (InterruptedException | ExecutionException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Test
    void addTransactionV2_whenACorporateActionHoldsItBack_storesItWithTheV2Flow() {
        // Given — a bonus recorded on 5 Jan, not yet performed for OWNER (W-270)
        bonusRecordedOn(JAN_5);

        // When — a V2 buy dated 5 Jan
        ResponseEntity<String> held = postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));

        // Then — held back, and the temporary says V2 received it
        assertTrue(held.getBody().contains("temporary"), held.getBody());
        assertEquals(TradeFlow.V2, pendingTradeRepository.findAll().stream()
                .filter(row -> OWNER.equals(row.getEmail())).findFirst().orElseThrow().getTradeFlow());
    }

    @Test
    void redrive_whenAV2BuyWaitedBesideASameDayV2Lot_keepsItAsItsOwnLot() {
        // Given — a V2 lot of 10 @ 100 on 5 Jan, and a waiting V2 buy of 10 @ 120 on 5 Jan (W-264a scenario 13, G-8)
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        waiting(trade(TransactionType.BUY, 10.0, 120.0, JAN_5), TradeFlow.V2);

        // When
        ResponseEntity<String> redriven = post(OWNER, "/api/v1/me/portfolio/temporary-transactions/redrive", null);

        // Then — a lot per buy: 10 @ 100 and 10 @ 120
        assertTrue(redriven.getBody().contains("Succeeded: 1"), redriven.getBody());
        List<AssetEntity> lots = lotsOf(OWNER);
        assertEquals(2, lots.size(), () -> "lots: " + lots);
        assertEquals(List.of(100.0, 120.0), lots.stream().map(AssetEntity::getPrice).sorted().toList());
        // the transaction it became records the flow it went through (W-283a1, D-580)
        assertEquals(List.of(TradeFlow.V2), redrivenFlows());
    }

    @Test
    void redrive_whenAHeldBuyIsRecorded_storesItAsItsOwnRowAndRemovesTheTemporary() {
        // Given — a waiting V2 buy of 10 @ 120 on 5 Jan, and nothing blocking it any more
        waiting(trade(TransactionType.BUY, 10.0, 120.0, JAN_5), TradeFlow.V2);
        String temporary = pendingTradeRepository.findAll().stream()
                .filter(row -> OWNER.equals(row.getEmail())).findFirst().orElseThrow().getId();

        // When
        ResponseEntity<String> redriven = post(OWNER, "/api/v1/me/portfolio/temporary-transactions/redrive", null);

        // Then — one trade, a row of its own linked back to the temporary, which is gone (W-470, D-1293)
        assertTrue(redriven.getBody().contains("Succeeded: 1"), redriven.getBody());
        List<TransactionEntity> rows = transactionsOf(OWNER);
        assertEquals(1, rows.size(), () -> "rows: " + rows);
        TransactionEntity recorded = rows.getFirst();
        assertFalse(temporary.equals(recorded.getId()), "the trade was written over its temporary");
        assertEquals(temporary, recorded.getSourceTempTransactionId());
        assertEquals(TransactionStatus.PROCESSED, recorded.getStatus());
        assertEquals(List.of(120.0), lotsOf(OWNER).stream().map(AssetEntity::getPrice).toList());
    }

    @Test
    void redrive_whenAV2SaleIsDatedBeforeTheOnlyLot_leavesTheLotAlone() {
        // Given — a V2 lot of 10 bought 5 Feb, and a waiting V2 sale of 5 dated 5 Jan
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, FEB_5));
        waiting(trade(TransactionType.SELL, 5.0, 150.0, JAN_5), TradeFlow.V2);

        // When
        ResponseEntity<String> redriven = post(OWNER, "/api/v1/me/portfolio/temporary-transactions/redrive", null);

        // Then — nothing was held on 5 Jan: the item fails and the lot keeps 10
        assertTrue(redriven.getBody().contains("Failed: 1"), redriven.getBody());
        assertThat(lotsOf(OWNER).getFirst().getQuantity()).isEqualTo(10.0);
    }

    @Test
    void redrive_whenATemporaryRecordsNoFlow_recordsItThroughV2() {
        // Given — a V2 lot of 10 @ 100 on 5 Jan, and a waiting buy of 10 @ 120 on 5 Jan stored before W-270, with no flow
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        waiting(trade(TransactionType.BUY, 10.0, 120.0, JAN_5), null);

        // When
        post(OWNER, "/api/v1/me/portfolio/temporary-transactions/redrive", null);

        // Then — V2 since W-416c: a lot per buy, 10 @ 100 and 10 @ 120, not V1's one lot of 20 @ 110
        assertEquals(List.of(100.0, 120.0), lotsOf(OWNER).stream().map(AssetEntity::getPrice).sorted().toList());
        assertEquals(List.of(TradeFlow.V2), redrivenFlows());
    }

    @Test
    void redrive_whenATemporaryRecordsV1_recordsItThroughV2() {
        // Given — the same waiting buy, stored by V1 before W-416c
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        waiting(trade(TransactionType.BUY, 10.0, 120.0, JAN_5), TradeFlow.V1);

        // When
        post(OWNER, "/api/v1/me/portfolio/temporary-transactions/redrive", null);

        // Then
        assertEquals(List.of(100.0, 120.0), lotsOf(OWNER).stream().map(AssetEntity::getPrice).sorted().toList());
        assertEquals(List.of(TradeFlow.V2), redrivenFlows());
    }


    @Test
    void addTransactionV2_whenALaterLotExists_sellsOnlyLotsHeldOnTheSaleDate() {
        // Given — lots of 10 on 5 Jan, 10 on 5 Feb and 10 on 5 Apr
        String path = "/api/v1/me/portfolio/transaction/v2";
        LocalDate apr5 = LocalDate.of(2026, 4, 5);
        post(OWNER, path, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        post(OWNER, path, trade(TransactionType.BUY, 10.0, 120.0, FEB_5));
        post(OWNER, path, trade(TransactionType.BUY, 10.0, 130.0, apr5));

        // When — a sale of 25 on 5 Mar, when only 10 + 10 = 20 were held
        ResponseEntity<String> sold = post(OWNER, path, trade(TransactionType.SELL, 25.0, 150.0, MAR_5));

        // Then — refused; all three lots keep 10, April's included
        assertEquals(400, sold.getStatusCode().value(), sold.getBody());
        List<AssetEntity> lots = lotsOf(OWNER);
        assertEquals(List.of(JAN_5, FEB_5, apr5), lots.stream().map(AssetEntity::getTransactionDate).toList());
        assertEquals(List.of(10.0, 10.0, 10.0), lots.stream().map(AssetEntity::getQuantity).toList());
    }

    @Test
    void getAllStocks_whenTwoAccountHoldersHoldOneStockAtOneBroker_showsARowEach() {
        // Given — 10 @ 100 for "Self", 10 @ 200 for "Spouse", same stock and broker (W-273, G-7; W-264a scenario 12)
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        Map<String, Object> spouse = trade(TransactionType.BUY, 10.0, 200.0, JAN_5);
        spouse.put("accountHolderId", holderId(OWNER, "Spouse"));
        postV2(OWNER, spouse);

        // When
        AssetResponse[] rows = get(OWNER, "/api/v1/me/portfolio/stocks", AssetResponse[].class).getBody();

        // Then — a row each: Self 10 @ ₹100, Spouse 10 @ ₹200
        assertEquals(2, rows.length, () -> "rows: " + List.of(rows));
        List<AssetResponse> byHolder = Arrays.stream(rows).sorted(Comparator.comparing(AssetResponse::getAccountHolder)).toList();
        assertEquals(List.of("Self", "Spouse"), byHolder.stream().map(AssetResponse::getAccountHolder).toList());
        assertEquals(List.of(10.0, 10.0), byHolder.stream().map(AssetResponse::getQuantity).toList());
        MoneyAssert.assertMoney(100.0, byHolder.get(0).getPrice());
        MoneyAssert.assertMoney(200.0, byHolder.get(1).getPrice());
    }

    @Test
    void downloadPortfolio_whenTwoAccountHoldersHoldOneStock_namesEachRowsHolder() throws IOException {
        // Given — the same two holdings (W-273 C2a)
        postV2(OWNER, trade(TransactionType.BUY, 10.0, 100.0, JAN_5));
        Map<String, Object> spouse = trade(TransactionType.BUY, 10.0, 200.0, JAN_5);
        spouse.put("accountHolderId", holderId(OWNER, "Spouse"));
        postV2(OWNER, spouse);

        // When
        ResponseEntity<byte[]> file = rest.exchange(URI.create(url("/api/v1/me/portfolio/stocks/download")),
                HttpMethod.POST, new HttpEntity<>(Map.of("entityName", "assets"), headers(OWNER)), byte[].class);

        // Then — two data rows, ACCOUNT HOLDER Self and Spouse
        try (Workbook book = new XSSFWorkbook(new ByteArrayInputStream(file.getBody()))) {
            Sheet sheet = book.getSheetAt(0);
            assertEquals(2, sheet.getLastRowNum());
            int holderColumn = columnOf(sheet.getRow(0), ExcelHeaders.ACCOUNT_HOLDER);
            List<String> holders = List.of(sheet.getRow(1).getCell(holderColumn).getStringCellValue(),
                    sheet.getRow(2).getCell(holderColumn).getStringCellValue());
            assertEquals(List.of("Self", "Spouse"), holders.stream().sorted().toList());
        }
    }

    @Test
    void addTransactionV2_whenFractionalLotsSumBelowTheirTrueTotal_sellsTheWholeHolding() {
        // Given — units 0.1 and 0.7 on two days: 0.8 held, summing to 0.7999999999999999 (W-274, G-2; scenario 6)
        postV2(OWNER, fundTrade(TransactionType.BUY, 0.1, 100.0, JAN_5));
        postV2(OWNER, fundTrade(TransactionType.BUY, 0.7, 100.0, FEB_5));

        // When — sell all 0.8
        ResponseEntity<String> sold = postV2(OWNER, fundTrade(TransactionType.SELL, 0.8, 110.0, MAR_5));

        // Then — sold, nothing left
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        assertEquals(0, lotsOf(OWNER).size(), () -> "lots left: " + lotsOf(OWNER));
    }

    @Test
    void addTransactionV2_whenFractionalSaleEmptiesTheLots_leavesNoHolding() {
        // Given — units 0.1 on 5 Jan and 0.2 on 5 Feb (W-274, G-5, PS-5; scenario 10)
        String path = "/api/v1/me/portfolio/transaction/v2";
        post(OWNER, path, fundTrade(TransactionType.BUY, 0.1, 100.0, JAN_5));
        post(OWNER, path, fundTrade(TransactionType.BUY, 0.2, 100.0, FEB_5));

        // When — sell all 0.3
        ResponseEntity<String> sold = post(OWNER, path, fundTrade(TransactionType.SELL, 0.3, 110.0, MAR_5));

        // Then — nothing is held, not a 2.8e-17-unit lot
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        assertEquals(0, lotsOf(OWNER).size(), () -> "lots left: " + lotsOf(OWNER));
        // and the sale is recorded against each lot whole — 0.1 and 0.2, not 0.19999999999999998
        List<Double> recorded = tradeOutcomeRepository.findAll().stream()
                .filter(row -> OWNER.equals(row.getEmail()))
                .map(TradeOutcomeEntity::getSellQuantity)
                .sorted()
                .toList();
        assertEquals(List.of(0.1, 0.2), recorded);
    }

    @Test
    void addTransactionV2_whenTheSaleExceedsTheHoldingByAWholeUnitFraction_isStillRefused() {
        // Given — 0.7 units held
        postV2(OWNER, fundTrade(TransactionType.BUY, 0.7, 100.0, JAN_5));

        // When — 0.8 asked, 0.1 more than held: far above the 1e-9 tolerance
        ResponseEntity<String> sold = postV2(OWNER, fundTrade(TransactionType.SELL, 0.8, 110.0, FEB_5));

        // Then
        assertEquals(400, sold.getStatusCode().value(), sold.getBody());
        assertThat(lotsOf(OWNER).getFirst().getQuantity()).isEqualTo(0.7);
    }

    @Test
    void getMutualFunds_whenAStoredLotHasNothingLeft_leavesItOut() {
        // Given — one fund lot of 0.5 units and a residue lot of 2.7755575615628914E-17 units left by a past V1 sale
        postV2(OWNER, fundTrade(TransactionType.BUY, 0.5, 100.0, JAN_5));
        Map<String, Object> other = fundTrade(TransactionType.BUY, 0.2, 100.0, FEB_5);
        other.put("stockCode", "OTHERFUND");
        postV2(OWNER, other);
        AssetEntity residue = lotsOf(OWNER).stream().filter(lot -> "OTHERFUND".equals(lot.getStockCode())).findFirst()
                .orElseThrow();
        residue.setQuantity(2.7755575615628914E-17);
        saveAsset(residue);

        // When
        AssetResponse[] rows = get(OWNER, "/api/v1/me/portfolio/mutual-funds", AssetResponse[].class).getBody();

        // Then — only the fund actually held (W-274 C2a, PS-11)
        assertEquals(List.of(STOCK), Arrays.stream(rows).map(AssetResponse::getStockCode).toList());
    }

    private static Map<String, Object> fundTrade(TransactionType type, double quantity, double price, LocalDate date) {
        Map<String, Object> body = trade(type, quantity, price, date);
        body.put("assetType", AssetType.MUTUAL_FUND.name());
        return body;
    }

    @Test
    void uploadTransactions_whenTwoRowsAreTheSameTrade_recordsBoth() throws IOException {
        // Given — a sheet with two identical buys of 10 on 5 Jan: two orders, filled alike (W-275, G-9; scenario 15)
        byte[] sheet = workbook(JAN_5, 2, true);

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then — both rows recorded: two transactions, 20 held, and the answer says 2 recorded
        assertEquals(200, uploaded.getStatusCode().value(), uploaded.getBody());
        assertEquals(2, transactionsOf(OWNER).size(), uploaded.getBody());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(20.0);
        assertTrue(uploaded.getBody().contains("2 recorded"), uploaded.getBody());
    }

    @Test
    void uploadTransactions_whenTheSameFileIsSentAgain_recordsNothingTwice() throws IOException {
        // Given — the two-row sheet, uploaded once
        byte[] sheet = workbook(JAN_5, 2, true);
        upload(OWNER, sheet, "Q1");

        // When — the same file again
        ResponseEntity<String> again = upload(OWNER, sheet, "Q1");

        // Then — still two transactions and 20 held; the answer says both were already recorded
        assertEquals(200, again.getStatusCode().value(), again.getBody());
        assertEquals(2, transactionsOf(OWNER).size(), again.getBody());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(20.0);
        assertTrue(again.getBody().contains("0 recorded") && again.getBody().contains("2 already recorded"),
                again.getBody());
    }

    @Test
    void uploadTransactions_whenTwoUsersSendTheSameFile_eachRecordsTheirOwn() throws IOException {
        // Given — one sheet's bytes
        byte[] sheet = workbook(JAN_5, 1, true);

        // When
        ResponseEntity<String> mine = upload(OWNER, sheet, "Q1");
        ResponseEntity<String> theirs = upload(OTHER, sheet, "Q1");

        // Then — the derived keys differ by user, so neither collides on the unique index
        assertEquals(200, mine.getStatusCode().value(), mine.getBody());
        assertEquals(200, theirs.getStatusCode().value(), theirs.getBody());
        assertEquals(1, transactionsOf(OWNER).size());
        assertEquals(1, transactionsOf(OTHER).size());
    }

    @Test
    void uploadTransactions_whenALaterFileHoldsTheTradesOfAnEarlierOne_recordsOnlyTheNewTrade() throws IOException {
        // Given — one buy of 10 INFY on 5 Jan uploaded; then a later export of that day holding it and a second, equal buy
        // (W-440a: the same trade in a file with other bytes)
        upload(OWNER, workbook(JAN_5, 1, true), "Q1");

        // When
        ResponseEntity<String> later = upload(OWNER, workbook(JAN_5, 2, true), "Q1");

        // Then — two trades in all, 20 held: the shared row recognised, the second recorded
        assertEquals(200, later.getStatusCode().value(), later.getBody());
        assertEquals(2, transactionsOf(OWNER).size(), later.getBody());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(20.0);
        assertTrue(later.getBody().contains("1 recorded, 1 already recorded"), later.getBody());
    }

    /**
     * A sheet of {@code rows} identical buys of 10 INFY @ ₹100 on {@code date}, on the Q1 sheet. The maturity date and
     * comment are written as blank cells, or left untouched as a spreadsheet program leaves an empty cell.
     */
    private static byte[] workbook(LocalDate date, int rows, boolean blankOptionalCells) throws IOException {
        String[] header = {"EMAIL", "STOCK CODE", "STOCK NAME", "EXCHANGE NAME", "BROKER NAME", "ASSET TYPE",
            "MATURITY DATE", "PRICE", "QUANTITY", "TRANSACTION TYPE", "TRANSACTION DATE", "BROKER CHARGES",
            "MISC CHARGES", "COMMENTS"};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Workbook book = new XSSFWorkbook()) {
            List.of("Q1", "Q2", "Q3", "Q4").forEach(book::createSheet);
            Sheet sheet = book.getSheet("Q1");
            Row top = sheet.createRow(0);
            for (int i = 0; i < header.length; i++) {
                top.createCell(i).setCellValue(header[i]);
            }
            CellStyle dateStyle = book.createCellStyle();
            dateStyle.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("yyyy-MM-dd"));
            for (int r = 1; r <= rows; r++) {
                Row row = sheet.createRow(r);
                row.createCell(0).setCellValue(OWNER);
                row.createCell(1).setCellValue(STOCK);
                row.createCell(2).setCellValue("Infosys");
                row.createCell(3).setCellValue("NSE");
                row.createCell(4).setCellValue("ZERODHA");
                row.createCell(5).setCellValue("EQUITY");
                if (blankOptionalCells) {
                    row.createCell(6);
                }
                row.createCell(7).setCellValue(100.0);
                row.createCell(8).setCellValue(10.0);
                row.createCell(9).setCellValue("BUY");
                row.createCell(10).setCellValue(java.sql.Date.valueOf(date));
                row.getCell(10).setCellStyle(dateStyle);
                row.createCell(11).setCellValue(0.0);
                row.createCell(12).setCellValue(0.0);
                if (blankOptionalCells) {
                    row.createCell(13);
                }
            }
            book.write(out);
        }
        return out.toByteArray();
    }

    @Test
    void uploadTransactions_whenAnEquityRowLeavesItsOptionalCellsUntouched_recordsIt() throws IOException {
        // Given — one equity buy of 10 whose maturity date and comment cells were never written (W-276, G-10; scenario 16)
        byte[] sheet = workbook(JAN_5, 1, false);

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then — an equity trade has no maturity date: recorded, 10 held
        assertEquals(200, uploaded.getStatusCode().value(), uploaded.getBody());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).as(uploaded.getBody()).isEqualTo(10.0);
    }

    @Test
    void uploadTransactions_whenACellDoesNotFitItsColumn_namesTheRowAndColumn() throws IOException {
        // Given — the first data row's PRICE holds text
        byte[] sheet = edited(workbook(JAN_5, 1, true), q1 -> q1.getRow(1).getCell(7).setCellValue("abc"));

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then — 400 naming row 1 and PRICE; nothing stored
        assertEquals(400, uploaded.getStatusCode().value(), uploaded.getBody());
        assertTrue(uploaded.getBody().contains("Row 1, PRICE"), uploaded.getBody());
        assertEquals(0, lotsOf(OWNER).size());
    }

    @Test
    void uploadTransactions_whenTheBrokerCellIsBlank_answers400NamingTheRow() throws IOException {
        // Given -- the first data row has no broker (W-302, D-609 C1a)
        byte[] sheet = edited(workbook(JAN_5, 1, true), q1 -> q1.getRow(1).getCell(4).setBlank());

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then -- refused with what is missing, not a 500; nothing stored
        assertEquals(400, uploaded.getStatusCode().value(), uploaded.getBody());
        assertTrue(uploaded.getBody().contains("Row 1, BROKER NAME: blank; one of [UPSTOX, FYERS, ZERODHA] is needed"),
                uploaded.getBody());
        assertEquals(0, lotsOf(OWNER).size());
    }

    @Test
    void uploadTransactions_whenTheRowNamesAnAccountHolder_recordsItOnTheLot() throws IOException {
        // Given -- a registered holder, and one trade naming it in another case and spacing (W-285, D-559; W-502a)
        String lakshmi = holderId(OWNER, "Lakshmi");
        byte[] sheet = edited(workbook(JAN_5, 1, true), q1 -> {
            q1.getRow(0).createCell(14).setCellValue("ACCOUNT HOLDER");
            q1.getRow(1).createCell(14).setCellValue("  LAKSHMI ");
        });

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then -- the lot is held by that holder, under its id; its name is the register's alone (W-502b)
        assertEquals(200, uploaded.getStatusCode().value(), uploaded.getBody());
        assertEquals(List.of(lakshmi), lotsOf(OWNER).stream().map(AssetEntity::getAccountHolderId).toList());
    }

    @Test
    void uploadTransactions_whenARowNamesAnUnregisteredHolder_refusesTheFileWithoutRepeatingTheName() throws IOException {
        // Given -- a typo of a registered holder's name (W-502a: before, it began a holding of its own)
        holderId(OWNER, "Lakshmi");
        byte[] sheet = edited(workbook(JAN_5, 2, true), q1 -> {
            q1.getRow(0).createCell(14).setCellValue("ACCOUNT HOLDER");
            q1.getRow(1).createCell(14).setCellValue("Lakshmi");
            q1.getRow(2).createCell(14).setCellValue("Lakshmii");
        });

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then -- 400 naming the row, and nothing recorded from the file
        assertEquals(400, uploaded.getStatusCode().value(), uploaded.getBody());
        assertTrue(uploaded.getBody().contains("Trade 2 names an account holder this account has not registered"),
                uploaded.getBody());
        assertFalse(uploaded.getBody().contains("Lakshmii"), uploaded.getBody());
        assertEquals(0, transactionsOf(OWNER).size());
    }

    @Test
    void uploadTransactions_whenTheRowNamesItsSegment_recordsIt() throws IOException {
        // Given -- one trade marked intraday (W-301, D-606)
        byte[] sheet = edited(workbook(JAN_5, 1, true), q1 -> {
            q1.getRow(0).createCell(14).setCellValue("SEGMENT");
            q1.getRow(1).createCell(14).setCellValue("INTRADAY");
        });

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then -- the transaction and the lot carry what the row said, not the defaults
        assertEquals(200, uploaded.getStatusCode().value(), uploaded.getBody());
        TransactionEntity transaction = transactionsOf(OWNER).getFirst();
        assertEquals(TradeSegment.INTRADAY, transaction.getSegment());
        assertEquals(TradeSegment.INTRADAY, lotsOf(OWNER).getFirst().getSegment());
    }

    @Test
    void uploadTransactions_whenAnEmptyRowFollowsTheData_skipsIt() throws IOException {
        // Given — one trade, then a row with only blank cells, as a spreadsheet keeps after formatting
        byte[] sheet = edited(workbook(JAN_5, 1, true), q1 -> {
            Row empty = q1.createRow(2);
            empty.createCell(0);
            empty.createCell(7);
        });

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then — the trade is recorded and the empty row ignored
        assertEquals(200, uploaded.getStatusCode().value(), uploaded.getBody());
        assertThat(lotsOf(OWNER).stream().mapToDouble(AssetEntity::getQuantity).sum()).as(uploaded.getBody()).isEqualTo(10.0);
    }

    @Test
    void uploadTransactions_whenAValueSitsUnderNoHeader_isRefused() throws IOException {
        // Given — the first data row has a value one column past COMMENTS, the last header (column 15)
        byte[] sheet = edited(workbook(JAN_5, 1, true), q1 -> q1.getRow(1).createCell(14).setCellValue("stray"));

        // When
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then
        assertEquals(400, uploaded.getStatusCode().value(), uploaded.getBody());
        assertTrue(uploaded.getBody().contains("Row 1") && uploaded.getBody().contains("column 15"), uploaded.getBody());
        assertEquals(0, lotsOf(OWNER).size());
    }

    @Test
    void addTransaction_whenTheStockCodeHasAnOuterSpace_isRefusedOnEveryEntry() throws IOException {
        // Given — "INFY " on V2, " INFY" in an upload: each would be stored as a stock apart from INFY (W-345; prod's
        // copy holds "MOTHERSON ", W-344)
        Map<String, Object> spaced = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        spaced.put("stockCode", STOCK + " ");
        byte[] sheet = edited(workbook(JAN_5, 1, true), q1 -> q1.getRow(1).getCell(1).setCellValue(" " + STOCK));

        // When
        ResponseEntity<String> v2 = post(OWNER, "/api/v1/me/portfolio/transaction/v2", spaced);
        ResponseEntity<String> uploaded = upload(OWNER, sheet, "Q1");

        // Then — each refused, naming the code; nothing stored
        assertEquals(List.of(400, 400), List.of(v2.getStatusCode().value(), uploaded.getStatusCode().value()));
        assertTrue(v2.getBody().contains("leading or trailing space"), v2.getBody());
        assertTrue(uploaded.getBody().contains("leading or trailing space"), uploaded.getBody());
        assertEquals(0, lotsOf(OWNER).size());
        assertEquals(0, transactionsOf(OWNER).size());
    }

    @Test
    void uploadTransactions_whenATradeBreaksATradeRule_refusesTheFileNamingTheTrade() throws IOException {
        // Given — three one-trade sheets: quantity 0, price −5, dated 1 Jan of next year (W-277, PS-1)
        byte[] zeroQuantity = edited(workbook(JAN_5, 1, true), q1 -> q1.getRow(1).getCell(8).setCellValue(0.0));
        byte[] negativePrice = edited(workbook(JAN_5, 1, true), q1 -> q1.getRow(1).getCell(7).setCellValue(-5.0));
        LocalDate nextYear = LocalDate.of(LocalDate.now().getYear() + 1, 1, 1);
        byte[] futureDate = edited(workbook(JAN_5, 1, true),
                q1 -> q1.getRow(1).getCell(10).setCellValue(java.sql.Date.valueOf(nextYear)));

        // When
        ResponseEntity<String> zero = upload(OWNER, zeroQuantity, "Q1");
        ResponseEntity<String> negative = upload(OWNER, negativePrice, "Q1");
        ResponseEntity<String> future = upload(OWNER, futureDate, "Q1");

        // Then — each refused, naming trade 1 and the rule; nothing stored
        assertEquals(List.of(400, 400, 400), List.of(zero.getStatusCode().value(), negative.getStatusCode().value(),
                future.getStatusCode().value()));
        assertTrue(zero.getBody().contains("Trade 1: Quantity must be greater than zero"), zero.getBody());
        assertTrue(negative.getBody().contains("Trade 1: Price must not be negative"), negative.getBody());
        assertTrue(future.getBody().contains("Trade 1: A trade cannot be dated in the future"), future.getBody());
        assertEquals(0, lotsOf(OWNER).size());
        assertEquals(0, transactionsOf(OWNER).size());
    }

    @Test
    void redrive_whenAWaitingTradeBreaksATradeRule_reportsItFailedAndChangesNothing() {
        // Given — a stored V2 temporary buy of quantity 0 (W-277, PS-1)
        waiting(trade(TransactionType.BUY, 0.0, 100.0, JAN_5), TradeFlow.V2);

        // When
        ResponseEntity<String> redriven = post(OWNER, "/api/v1/me/portfolio/temporary-transactions/redrive", null);

        // Then — failed with the rule's reason; no lot, the temporary stays
        assertTrue(redriven.getBody().contains("Failed: 1"), redriven.getBody());
        assertTrue(redriven.getBody().contains("Quantity must be greater than zero"), redriven.getBody());
        assertEquals(0, lotsOf(OWNER).size());
        assertEquals(com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus.PENDING,
                pendingTradeRepository.findAll().stream().filter(row -> OWNER.equals(row.getEmail())).findFirst().orElseThrow().getStatus());
    }

    @Test
    void addTransactionV2_whenPriceIsMissing_answers400NamingIt() {
        // Given — a buy with no price (W-278, G-1, PS-2; scenario 5)
        Map<String, Object> body = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        body.remove("price");

        // When
        ResponseEntity<String> answer = postV2(OWNER, body);

        // Then — the caller's mistake, named; nothing stored
        assertEquals(400, answer.getStatusCode().value(), answer.getBody());
        assertTrue(answer.getBody().contains("Price is required"), answer.getBody());
        assertEquals(0, lotsOf(OWNER).size());
    }

    @Test
    void getStocks_whenTheDateRangeIsMissingOrIncomplete_answers400NamingIt() {
        // When — no dateRange at all (scenario 29), and one without its end date
        ResponseEntity<String> none = post(OWNER, "/api/v1/me/portfolio/stocks/search", Map.of());
        ResponseEntity<String> noEnd = post(OWNER, "/api/v1/me/portfolio/stocks/search",
                Map.of("dateRange", Map.of("startDate", "2026-01-01")));

        // Then
        assertEquals(List.of(400, 400), List.of(none.getStatusCode().value(), noEnd.getStatusCode().value()));
        assertTrue(none.getBody().contains("A date range is required"), none.getBody());
        assertTrue(noEnd.getBody().contains("A date range is required"), noEnd.getBody());
    }

    @Test
    void downloadPortfolio_whenNoEntityIsNamed_answers400NamingTheChoices() {
        // When — the body names no entity (scenario 24)
        ResponseEntity<String> answer = post(OWNER, "/api/v1/me/portfolio/stocks/download", Map.of());

        // Then
        assertEquals(400, answer.getStatusCode().value(), answer.getBody());
        assertTrue(answer.getBody().contains("Name the entity to export"), answer.getBody());
    }

    @Test
    void addTransactionV2_whenTheBuyIsIntraday_recordsTheSegmentOnTheTransactionAndTheLot() {
        // Given — the seeded rate cards (W-292, D-585)
        chargeSeederService.seed("integration-test");
        Map<String, Object> intraday = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        intraday.put("segment", TradeSegment.INTRADAY.name());

        // When — a V2 intraday buy
        ResponseEntity<String> bought = postV2(OWNER, intraday);

        // Then — the transaction and the lot say intraday, not the entities' delivery default
        assertEquals(200, bought.getStatusCode().value(), bought.getBody());
        assertEquals(TradeSegment.INTRADAY, transactionsOf(OWNER).getFirst().getSegment());
        assertEquals(TradeSegment.INTRADAY, lotsOf(OWNER).getFirst().getSegment());
    }

    @Test
    void addTransactionV2_whenAnIntradayLotIsSold_recordsTheSaleSegmentOnTheOutcomeRow() {
        // Given -- an intraday buy of 10 on 5 Jan (W-295, D-592)
        chargeSeederService.seed("integration-test");
        String path = "/api/v1/me/portfolio/transaction/v2";
        Map<String, Object> buy = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        buy.put("segment", TradeSegment.INTRADAY.name());
        post(OWNER, path, buy);
        Map<String, Object> sell = trade(TransactionType.SELL, 10.0, 101.0, JAN_5);
        sell.put("segment", TradeSegment.INTRADAY.name());

        // When -- the same 10 sold intraday
        ResponseEntity<String> sold = post(OWNER, path, sell);

        // Then -- the row carries the segment P&L files it under
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        TradeOutcomeEntity row = tradeOutcomeRepository.findAll().stream()
                .filter(outcome -> OWNER.equals(outcome.getEmail())).findFirst().orElseThrow();
        assertEquals(TradeSegment.INTRADAY, row.getSegment());
    }

    @Test
    void addTransactionV2_whenAnIntradayLotIsSold_recordsTheBuySegmentOnTheOutcomeRow() {
        // Given — a V2 intraday buy of 10 on 5 Jan (W-292, D-585)
        chargeSeederService.seed("integration-test");
        Map<String, Object> buy = trade(TransactionType.BUY, 10.0, 100.0, JAN_5);
        buy.put("segment", TradeSegment.INTRADAY.name());
        postV2(OWNER, buy);
        Map<String, Object> sell = trade(TransactionType.SELL, 10.0, 101.0, JAN_5);
        sell.put("segment", TradeSegment.INTRADAY.name());

        // When — the same 10 sold intraday the same day
        ResponseEntity<String> sold = postV2(OWNER, sell);

        // Then — the row's buy side is the lot's segment, which is now intraday
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        TradeOutcomeEntity row = tradeOutcomeRepository.findAll().stream()
                .filter(outcome -> OWNER.equals(outcome.getEmail())).findFirst().orElseThrow();
        assertEquals(TradeSegment.INTRADAY, row.getBuySegment());
        assertEquals(TradeSegment.INTRADAY, row.getSellSegment());
    }

    private static byte[] edited(byte[] workbook, Consumer<Sheet> change) throws IOException {
        try (Workbook book = new XSSFWorkbook(new ByteArrayInputStream(workbook))) {
            change.accept(book.getSheet("Q1"));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);
            return out.toByteArray();
        }
    }

    private void bonusRecordedOn(LocalDate recordDate) {
        CorporateActionEntity bonus = new CorporateActionEntity();
        bonus.setStockCode(STOCK);
        bonus.setStockName("Infosys");
        bonus.setType(CorporateActionType.BONUS);
        bonus.setRecordDate(recordDate);
        bonus.setExDate(recordDate);
        bonus.setPriority(1);
        bonus.setAssetType(AssetType.EQUITY);
        corporateActionRepository.save(bonus);
    }

    /** The flow on each transaction a redrive stored, told apart from its temporary by the link back to it. */
    private List<TradeFlow> redrivenFlows() {
        return transactionRepository.findAll().stream()
                .filter(transaction -> transaction.getSourceTempTransactionId() != null)
                .map(TransactionEntity::getTradeFlow)
                .toList();
    }

    private void waiting(Map<String, Object> trade, TradeFlow flow) {
        TransactionEntity temp = new TransactionEntity();
        temp.setEmail(OWNER);
        temp.setAccountHolderId(ownHolderId(OWNER));
        temp.setStockCode(STOCK);
        temp.setBrokerName(BrokerName.ZERODHA);
        temp.setTransactionType(TransactionType.valueOf((String) trade.get("transactionType")));
        temp.setStatus(TransactionStatus.TEMPORARY);
        temp.setTradeFlow(flow);
        temp.setAssetRequest(asRequest(trade));
        savePendingTemporary(temp);
    }

    private static int columnOf(Row header, String name) {
        for (Cell cell : header) {
            if (name.equals(cell.getStringCellValue())) {
                return cell.getColumnIndex();
            }
        }
        throw new IllegalStateException("No column " + name);
    }

    private static AssetRequest asRequest(Map<String, Object> body) {
        AssetRequest request = new AssetRequest();
        request.setStockCode((String) body.get("stockCode"));
        request.setStockName((String) body.get("stockName"));
        request.setExchangeName((String) body.get("exchangeName"));
        request.setBrokerName(BrokerName.valueOf((String) body.get("brokerName")));
        request.setAssetType(AssetType.valueOf((String) body.get("assetType")));
        request.setPrice((Double) body.get("price"));
        request.setQuantity((Double) body.get("quantity"));
        request.setTransactionType(TransactionType.valueOf((String) body.get("transactionType")));
        request.setAccountHolder((String) body.get("accountHolder"));
        request.setTransactionDate(LocalDate.parse((String) body.get("transactionDate")));
        return request;
    }

    private static RestTemplate lenientRestTemplate() {
        RestTemplate template = new RestTemplate();
        template.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        return template;
    }

    private static Map<String, Object> trade(TransactionType type, double quantity, double price, LocalDate date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", STOCK);
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", BrokerName.ZERODHA.name());
        body.put("assetType", AssetType.EQUITY.name());
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionType", type.name());
        body.put("transactionDate", date.toString());
        return body;
    }

    private String url(String path) {
        return "http://localhost:" + RestAssured.port + path;
    }

    private HttpHeaders headers(String email) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    private ResponseEntity<String> post(String email, String path, Object body) {
        return rest.exchange(URI.create(url(path)), HttpMethod.POST, new HttpEntity<>(body, headers(email)), String.class);
    }

    private ResponseEntity<String> postV2(String email, Map<String, Object> body) {
        return post(email, "/api/v1/me/portfolio/transaction/v2", body);
    }

    private <T> ResponseEntity<T> get(String email, String path, Class<T> type) {
        return rest.exchange(URI.create(url(path)), HttpMethod.GET, new HttpEntity<>(headers(email)), type);
    }

    private ResponseEntity<String> upload(String email, byte[] content, String quarter) {
        HttpHeaders headers = headers(email);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return "trades.xlsx";
            }
        });
        String path = "/api/v1/me/portfolio/transactions/uploads?quarter=" + quarter;
        return rest.exchange(URI.create(url(path)), HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }

    private List<AssetEntity> lotsOf(String email) {
        return portfolioRepository.findAll().stream()
                .filter(lot -> email.equals(lot.getEmail()))
                .sorted(Comparator.comparing(AssetEntity::getTransactionDate))
                .toList();
    }

    private List<TransactionEntity> transactionsOf(String email) {
        return transactionRepository.findAll().stream()
                .filter(transaction -> email.equals(transaction.getEmail()))
                .toList();
    }


    /** A page of a user's trades as the route answers it since W-358c3b: the rows are under {@code content}. */
    private record TransactionsPage(List<TransactionResponse> content) {
    }
}
