package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PendingTradeRepository;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** W-596 (D-1433): a broker row whose symbol is not registered is held, and released once its alias is. */
class UnknownInstrumentIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "unknown-symbol@example.com";
    private static final String ADMIN = "unknown-symbol-admin@example.com";
    private static final String HOLDER = "Self";
    private static final String ACME_ISIN = "INE000A01011";

    @Autowired
    private PendingTradeRepository pendingTradeRepository;

    @BeforeEach
    void registerAcmeAndSetTheStart() {
        registerAliases(alias("ISIN", null, ACME_ISIN, "ACME"), alias("BROKER_SYMBOL", "FYERS", "ACME LTD", "ACME"));
        setFyersStart();
    }

    @Test
    void importTrades_whenAFyersRowNamesAnUnregisteredSymbol_holdsItAndRecordsItOnceTheAliasIsRegistered() {
        // Given — 5 ACME bought 01 May, 3 under an old symbol 02 May, 2 sold 05 May; the old symbol is not registered
        byte[] file = BrokerImportIntegrationTest.fyers(
                row("ACME LTD", "01 May 2025, 10:00:00 AM", "BUY", "5.00", "100.00", "500.00", "1001"),
                row("ACME OLD", "02 May 2025, 10:00:00 AM", "BUY", "3.00", "110.00", "330.00", "1002"),
                row("ACME LTD", "05 May 2025, 10:00:00 AM", "SELL", "2.00", "120.00", "240.00", "1003"));

        // When
        importFile(file).statusCode(200).body(containsString("2 recorded")).body(containsString("1 held"));

        // Then — the file is not refused; the old symbol's row is held as written
        assertThat(pendingTradeRepository.findAll()).singleElement().satisfies(held -> {
            assertThat(held.getReasonCode()).isEqualTo(PendingReasonCode.UNKNOWN_INSTRUMENT);
            assertThat(held.getStockCode()).isEqualTo("ACME OLD");
            assertThat(held.getInstrumentKind()).isEqualTo(InstrumentAliasKind.BROKER_SYMBOL);
        });

        // When — the owner registers the old symbol
        registerAliases(alias("BROKER_SYMBOL", "FYERS", "ACME OLD", "ACME"));

        // Then — recorded under ACME before the 05 May sale (the key rebuilt): 5 + 3 - 2 = 6 held
        assertThat(pendingTradeRepository.findAll()).singleElement().satisfies(held -> {
            assertThat(held.getStatus()).isEqualTo(PendingTradeStatus.RECORDED);
            assertThat(held.getStockCode()).isEqualTo("ACME");
            assertThat(held.getInstrumentKind()).isNull();
        });
        assertThat(transactionsOf(USER)).hasSize(3).allSatisfy(trade -> assertThat(trade.getStockCode()).isEqualTo("ACME"));
        assertMoney(6.0, lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum());
    }

    @Test
    void importTrades_whenAnUnregisteredSaleHasNoHoldingOnceRegistered_staysHeldAsExceedingIt() {
        // Given — a sale of 5 under an old symbol, nothing bought before it
        importFile(BrokerImportIntegrationTest.fyers(row("ACME OLD", "02 May 2025, 10:00:00 AM", "SELL", "5.00", "110.00", "550.00", "1004")))
                .statusCode(200).body(containsString("1 held"));

        // When
        registerAliases(alias("BROKER_SYMBOL", "FYERS", "ACME OLD", "ACME"));

        // Then — still held, now for what it is: a sale larger than its holding, under the resolved code (W-586b)
        assertThat(pendingTradeRepository.findAll()).singleElement().satisfies(held -> {
            assertThat(held.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
            assertThat(held.getReasonCode()).isEqualTo(PendingReasonCode.EXCEEDS_HOLDING);
            assertThat(held.getStockCode()).isEqualTo("ACME");
            assertThat(held.getInstrumentKind()).isNull();
        });
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void resolve_whenAnUnregisteredSymbolIsAnsweredNotATrade_closesItWithNothingRecorded() {
        // Given — a buy under a symbol that will never be registered
        importFile(BrokerImportIntegrationTest.fyers(row("DELISTED", "02 May 2025, 10:00:00 AM", "BUY", "5.00", "10.00", "50.00", "1005")))
                .statusCode(200).body(containsString("1 held"));
        String id = pendingTradeRepository.findAll().getFirst().getId();

        // When
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "NOT_A_TRADE")).post("/api/v1/me/portfolio/pending-trades/" + id + "/resolution")
                .then().statusCode(200);

        // Then
        assertThat(pendingTradeRepository.findById(id)).get().extracting(PendingTradeEntity::getStatus)
                .isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(transactionsOf(USER)).isEmpty();
    }

    private static String[] row(String symbol, String dateTime, String side, String quantity, String price, String total,
                                String orderId) {
        return new String[] {symbol, symbol, dateTime, side, "Delivery", quantity, price, total, "Equity",
            "=\"" + orderId + "\"", "=\"" + orderId + "\""};
    }

    private static Map<String, Object> alias(String kind, String brokerName, String value, String stockCode) {
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", kind);
        alias.put("brokerName", brokerName);
        alias.put("value", value);
        alias.put("stockCode", stockCode);
        return alias;
    }

    @SafeVarargs
    private void registerAliases(Map<String, Object>... aliases) {
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(aliases))).post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    /** Sent through {@link HttpClient}: a RestAssured call other than POST throws inside its Groovy dispatch in this suite. */
    private void setFyersStart() {
        String body = "{\"brokerName\":\"FYERS\",\"accountHolderId\":\"" + holderId(USER, HOLDER) + "\",\"startsOn\":\"2025-04-01\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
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

    private ValidatableResponse importFile(byte[] file) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "tradebook.csv", file)
                .multiPart("brokerName", "FYERS").multiPart("accountHolderId", holderId(USER, HOLDER))
                .multiPart("exchangeName", "NSE").post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private List<TransactionEntity> transactionsOf(String email) {
        return transactionRepository.findAll().stream().filter(trade -> email.equals(trade.getEmail())).toList();
    }

    private List<AssetEntity> lotsOf(String email) {
        return portfolioRepository.findAll().stream().filter(lot -> email.equals(lot.getEmail()) && lot.getQuantity() > 0).toList();
    }
}
