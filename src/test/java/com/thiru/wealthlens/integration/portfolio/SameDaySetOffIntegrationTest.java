package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

/**
 * One day's buys and sales of a share in a broker's file (W-616). The files are Fyers', every row marked {@code Delivery}: the broker's
 * word for the order does not make the quantity squared off that day a delivery. Every expected figure is worked by hand in
 * {@code plans/W-616.md (tag docs-history-m6)}.
 */
class SameDaySetOffIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "same-day@example.com";
    private static final String ADMIN = "same-day-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String NSE = "NSE";
    private static final String HEADER = "Symbol name,Symbol code,Date & time,Side,Product type,Qty,Traded price,Total value,"
            + "Segment,Exchange order ID,OMS order ID";

    @Autowired
    private PendingTradeRepository pendingTradeRepository;

    @BeforeEach
    void registerTheShare() {
        putOnFile(List.of(alias("ISIN", null, isinFor("ACME")), alias("BROKER_SYMBOL", "FYERS", "ACME")));
    }

    /** Buy 50 at 100, sell 30 at 110 on one day, nothing held: 30 squared off, a lot of 20 at 100 delivered (W-616). */
    @Test
    void importTrades_whenAShareIsBoughtAndSoldOnOneDay_recordsTheMatchedQuantityAsIntraday() {
        // Given
        setStart();
        byte[] file = tradebook(row("2025-05-02", "buy", 50, 100, "O1"), row("2025-05-02", "sell", 30, 110, "O2"));

        // When
        importFile(file, NSE).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("3 recorded, 0 already recorded").contains("30 ACME bought and sold on 2025-05-02 recorded as intraday"));

        // Then
        assertThat(sidesAndNatures()).containsExactlyInAnyOrder("BUY 30.0 INTRADAY", "SELL 30.0 INTRADAY", "BUY 20.0 DELIVERY");
        assertThat(lots()).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualTo(20.0);
            assertMoney(100.0, lot.getPrice());
        });
        assertThat(tradeOutcomeRepository.findByEmail(USER)).isEmpty();

        // When — the same file again
        importFile(file, NSE).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("0 recorded, 2 already recorded"));

        // Then — the split row is not recorded twice
        assertThat(trades()).hasSize(3);
    }

    /** 10 held at 80; sell 7 at 110, then buy 5 at 100: 5 squared off, 2 sold from the old lot, 8 left at 80 (W-616). */
    @Test
    void importTrades_whenTheDaysSaleComesBeforeItsBuy_sellsOnlyTheNetQuantityFromTheHolding() {
        // Given
        setStart();
        importFile(tradebook(row("2025-05-02", "buy", 10, 80, "O1")), NSE).expectStatus().isEqualTo(200);

        // When
        importFile(tradebook(row("2025-05-05", "sell", 7, 110, "O2"), row("2025-05-05", "buy", 5, 100, "O3")),
                NSE)
                .expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("3 recorded"));

        // Then
        assertThat(lots()).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualTo(8.0);
            assertMoney(80.0, lot.getPrice());
        });
        assertThat(tradeOutcomeRepository.findByEmail(USER)).singleElement()
                .satisfies(row -> assertThat(row.getSellQuantity()).isEqualTo(2.0));
    }

    @Test
    void importTrades_whenTheMatchedPartBreaksEven_isNotTakenForAReturnedTender() {
        // Given
        setStart();

        // When — 30 of the 50 bought at 100 are sold at 100
        importFile(tradebook(row("2025-05-02", "buy", 50, 100, "O1"), row("2025-05-02", "sell", 30, 100, "O2")),
                NSE)
                .expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("3 recorded"));

        // Then
        assertThat(pendingTradeRepository.findAll()).isEmpty();
        assertThat(lots()).singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(20.0));
    }

    @Test
    void importTrades_whenPartOfTheDayWasImportedBefore_leavesTheRestAsDeliveryAndSaysSo() {
        // Given — the buy alone is imported first
        setStart();
        String buy = row("2025-05-02", "buy", 10, 100, "O1");
        importFile(tradebook(buy), NSE).expectStatus().isEqualTo(200);

        // When — the whole day follows
        importFile(tradebook(buy, row("2025-05-02", "sell", 4, 110, "O2")), NSE).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 recorded, 1 already recorded").contains("part of that day was recorded by an earlier import"));

        // Then
        assertThat(sidesAndNatures()).containsExactlyInAnyOrder("BUY 10.0 DELIVERY", "SELL 4.0 DELIVERY");
    }

    @Test
    void importTrades_whenTheDaysBuyWasEnteredByHand_isNotSplitSoItIsStillRecognised() {
        // Given — 10 at 100 entered by hand
        setStart();
        buyThroughV2(10, "2025-05-02");

        // When
        importFile(tradebook(row("2025-05-02", "buy", 10, 100, "O1"), row("2025-05-02", "sell", 4, 110, "O2")),
                NSE)
                .expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("2 held for your answer").contains("a trade of that day was entered by hand"));

        // Then — the buy is not recorded a second time
        assertThat(trades()).hasSize(1);
    }

    /** A held day whose sale came first is released sale first, before the buy it squares off is recorded (W-616). */
    @Test
    void record_whenAHeldDaySoldBeforeItBought_releasesTheIntradayPairAndTheRest() {
        // Given — a sale of 4 with nothing held keeps the next day's rows waiting
        setStart();
        importFile(tradebook(row("2025-05-02", "sell", 4, 150, "O1"), row("2025-05-05", "sell", 5, 110, "O2"),
                row("2025-05-05", "buy", 5, 100, "O3")), NSE)
                .expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("3 held"));

        // When — an opening of 10 covers it
        recordOpening(10);

        // Then
        assertThat(pendingTradeRepository.findAll()).extracting(PendingTradeEntity::getStatus).containsOnly(PendingTradeStatus.RECORDED);
        assertThat(sidesAndNatures()).contains("SELL 5.0 INTRADAY", "BUY 5.0 INTRADAY");
        assertThat(lots()).singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(6.0));
    }

    private List<String> sidesAndNatures() {
        return trades().stream()
                .map(trade -> trade.getTransactionType() + " " + trade.getQuantity() + " " + trade.getTradeNature()).toList();
    }

    private static Map<String, Object> alias(String kind, String broker, String value) {
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", kind);
        alias.put("brokerName", broker);
        alias.put("value", value);
        alias.put("stockCode", "ACME");
        return alias;
    }

    /** One Fyers line; every row carries one time, so a day's rows are recorded in the order the file lists them. */
    private static String row(String date, String side, double quantity, double price, String orderId) {
        String[] parts = date.split("-");
        return "ACME,ACME,\"" + parts[2] + " May " + parts[0] + ", 10:15:30 AM\"," + side.toUpperCase(Locale.ROOT) + ",Delivery,"
                + amount(quantity) + "," + amount(price) + "," + amount(quantity * price) + ",Equity,"
                + orderCell(orderId) + "," + orderCell(orderId);
    }

    private static String amount(double value) {
        return "\"" + String.format(Locale.ENGLISH, "%,.2f", value) + "\"";
    }

    private static String orderCell(String id) {
        return "\"=\"\"" + id + "\"\"\"";
    }

    private static byte[] tradebook(String... rows) {
        return ("Report Title,Tradebook report\n\n" + HEADER + "\n" + String.join("\n", rows) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private ResponseSpec importFile(byte[] file, String exchange) {
        return client.post().uri("/api/v1/me/portfolio/transactions/broker-imports")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.csv", file).with("brokerName", "FYERS").with("accountHolderId", holderId(USER, HOLDER)).with("exchangeName", exchange).parts())
                .exchange();
    }

    private void setStart() {
        String body = "{\"brokerName\":\"FYERS\",\"accountHolderId\":\"" + holderId(USER, HOLDER) + "\",\"startsOn\":\"2025-04-01\"}";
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

    private void buyThroughV2(double quantity, String date) {
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("stockCode", "ACME", "stockName", "Acme Ltd", "exchangeName", NSE, "brokerName", "FYERS", "accountHolderId", holderId(USER, HOLDER), "assetType", "EQUITY", "transactionType", "BUY", "quantity", quantity, "price", 100.0, "transactionDate", date))
                .exchange().expectStatus().isEqualTo(200);
    }

    private void recordOpening(int quantity) {
        client.post().uri("/api/v1/me/portfolio/movements").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.ofEntries(Map.entry("stockCode", "ACME"), Map.entry("isin", isinFor("ACME")), Map.entry("brokerName", "FYERS"), Map.entry("direction", "CREDIT"), Map.entry("reasonCode", "OPENING_POSITION"), Map.entry("movementDate", "2025-05-01"), Map.entry("acquisitionDate", "2025-04-01"), Map.entry("acquisitionDateBound", "EXACT"), Map.entry("acquisitionMode", "PURCHASE"), Map.entry("quantity", quantity), Map.entry("unitCost", 100), Map.entry("accountHolderId", holderId(USER, HOLDER))))
                .exchange().expectStatus().isEqualTo(201);
    }

    private List<TransactionEntity> trades() {
        return transactionRepository.findAll().stream().filter(trade -> USER.equals(trade.getEmail())).toList();
    }

    private List<AssetEntity> lots() {
        return portfolioRepository.findAll().stream().filter(lot -> USER.equals(lot.getEmail()) && lot.getQuantity() > 0).toList();
    }
}
