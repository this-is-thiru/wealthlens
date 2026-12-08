package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;

import com.thiru.wealthlens.corporate.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.model.DemergerDetail;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A security trade carries the ISIN the registry holds for its code on the trade day (W-522, D-1298 D3, C1a): the transaction as
 * traded, the lot as acquired, the sale outcome as sold; a corporate action's allotment the ISIN in force on its day (C2a); stored
 * rows are filled by runbook §1.39. ISINs and codes are made up in the registry's shape. Days by hand: {@link #OLD} is ACME's until
 * 2024-05-31, {@link #NEW} from 2024-06-01, both ends inclusive (W-521 C1a).
 */
class TradeIsinIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "trade-isin@example.com";
    private static final String TRADE_ROUTE = "/api/v1/me/portfolio/transaction/v2";
    private static final String OLD = "INE000TEST01";
    private static final String NEW = "INE000TEST02";
    private static final String OTHER = "INE000TEST03";
    private static final LocalDate LAST_OLD_DAY = LocalDate.of(2024, 5, 31);
    private static final LocalDate FIRST_NEW_DAY = LocalDate.of(2024, 6, 1);
    private static final Path RUNBOOK = Path.of("..", "docs", "taxplanning-build", "post-deployment-runbook.md");
    private static final Pattern FILL = Pattern.compile("<<'ISINFILL'\\n(.*?)\\nISINFILL\\n", Pattern.DOTALL);

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    @Autowired
    private CorporateActionService corporateActionService;

    @Test
    void addTransactionV2_whenTheCodeHasNoIsinOnTheDay_isRefusedNamingIt() {
        // When
        trade(buy("NOISIN", "2024-05-31")).statusCode(400)
                .body("detail", allOf(containsString("NOISIN"), containsString("2024-05-31"), containsString("instrument-aliases")));

        // Then
        assertThat(transactionRepository.findByEmail(OWNER)).isEmpty();
        assertThat(portfolioRepository.findByEmail(OWNER)).isEmpty();
    }

    @Test
    void addTransactionV2_whenTheCodeHasAnOpenIsin_storesItOnTheTransactionAndTheLotAndAnswersIt() throws Exception {
        // Given
        register(OLD, "ACME", null, null);

        // When
        trade(buy("ACME", "2024-05-31")).statusCode(200);

        // Then
        assertThat(transactionRepository.findByEmail(OWNER)).extracting(TransactionEntity::getIsin).containsExactly(OLD);
        assertThat(portfolioRepository.findByEmail(OWNER)).extracting(AssetEntity::getIsin).containsExactly(OLD);
        HttpResponse<String> listed = get("/api/v1/me/portfolio/transactions");
        assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
        assertThat(JsonPath.from(listed.body()).getList("content.isin", String.class)).containsExactly(OLD);
    }

    @Test
    void addTransactionV2_whenTheCodeChangedIsin_eachTradeTakesTheOneOfItsDayAndTheSaleOutcomeTheSales() {
        // Given
        registerTheChange();

        // When — 10 bought on the old ISIN's last day, 10 on the new one's first, 5 sold two days later (from the first lot, FIFO)
        trade(buy("ACME", "2024-05-31")).statusCode(200);
        trade(buy("ACME", "2024-06-01")).statusCode(200);
        trade(trade("ACME", "SELL", "2024-06-03", 5)).statusCode(200);

        // Then
        assertThat(transactionRepository.findByEmail(OWNER)).extracting(TransactionEntity::getTransactionDate, TransactionEntity::getIsin)
                .containsExactlyInAnyOrder(tuple(LAST_OLD_DAY, OLD),
                        tuple(FIRST_NEW_DAY, NEW),
                        tuple(LocalDate.of(2024, 6, 3), NEW));
        assertThat(portfolioRepository.findByEmail(OWNER)).extracting(AssetEntity::getTransactionDate, AssetEntity::getIsin)
                .containsExactlyInAnyOrder(tuple(LAST_OLD_DAY, OLD),
                        tuple(FIRST_NEW_DAY, NEW));
        List<TradeOutcomeEntity> outcomes = tradeOutcomeRepository.findByEmail(OWNER);
        assertThat(outcomes).extracting(TradeOutcomeEntity::getBuyDate, TradeOutcomeEntity::getIsin)
                .containsExactly(tuple(LAST_OLD_DAY, NEW));
    }

    @Test
    void addTransactionV2_whenTheRequestNamesAnIsinNotInForce_isRefusedNamingBoth() {
        // Given
        registerTheChange();
        register(OTHER, "OTHERCO", null, null);
        Map<String, Object> namingTheNew = buy("ACME", "2024-05-31");
        namingTheNew.put("isin", NEW);
        Map<String, Object> namingAnotherCodes = buy("ACME", "2024-05-31");
        namingAnotherCodes.put("isin", OTHER);

        // When / Then
        trade(namingTheNew).statusCode(400).body("detail", allOf(containsString(NEW), containsString(OLD), containsString("ACME")));
        trade(namingAnotherCodes).statusCode(400).body("detail", allOf(containsString(OTHER), containsString(OLD)));
        assertThat(transactionRepository.findByEmail(OWNER)).isEmpty();
    }

    @Test
    void addTransactionV2_whenTheRequestNamesTheIsinInForce_recordsIt() {
        // Given
        registerTheChange();
        Map<String, Object> namingTheOld = buy("ACME", "2024-05-31");
        namingTheOld.put("isin", OLD);

        // When
        trade(namingTheOld).statusCode(200);

        // Then
        assertThat(transactionRepository.findByEmail(OWNER)).extracting(TransactionEntity::getIsin).containsExactly(OLD);
    }

    @Test
    void addTransactionV2_whenAnFdNamesAnIsin_isRefusedAndWithoutOneIsRecordedWithNone() {
        // Given
        Map<String, Object> deposit = fixedDeposit();
        Map<String, Object> depositNamingAnIsin = fixedDeposit();
        depositNamingAnIsin.put("isin", OLD);

        // When / Then
        trade(depositNamingAnIsin).statusCode(400).body("detail", allOf(containsString("FD"), containsString(OLD)));
        trade(deposit).statusCode(200);
        assertThat(transactionRepository.findByEmail(OWNER)).extracting(TransactionEntity::getIsin).containsExactly((String) null);
    }

    @Test
    void redrive_whenATemporaryWasStoredWithoutAnIsin_recordsTheRegistrysOne() {
        // Given — a trade held before W-522, its request without an ISIN
        register(OLD, "ACME", null, null);
        AssetRequest stored = new AssetRequest();
        stored.setStockCode("ACME");
        stored.setStockName("ACME Ltd");
        stored.setExchangeName("NSE");
        stored.setBrokerName(BrokerName.ZERODHA);
        stored.setAccountHolderId(ownHolderId(OWNER));
        stored.setAssetType(AssetType.EQUITY);
        stored.setTransactionType(TransactionType.BUY);
        stored.setTransactionDate(LAST_OLD_DAY);
        stored.setPrice(100.0);
        stored.setQuantity(10.0);
        TransactionEntity temporary = new TransactionEntity();
        temporary.setEmail(OWNER);
        temporary.setAccountHolderId(ownHolderId(OWNER));
        temporary.setStockCode("ACME");
        temporary.setBrokerName(BrokerName.ZERODHA);
        temporary.setAssetType(AssetType.EQUITY);
        temporary.setStatus(TransactionStatus.TEMPORARY);
        temporary.setTransactionType(TransactionType.BUY);
        temporary.setTransactionDate(LAST_OLD_DAY);
        temporary.setQuantity(10.0);
        temporary.setPrice(100.0);
        temporary.setAssetRequest(stored);
        transactionRepository.save(temporary);

        // When
        given().header("Authorization", "Bearer " + generateToken(OWNER)).contentType(ContentType.JSON)
                .post("/api/v1/me/portfolio/temporary-transactions/redrive").then().statusCode(200);

        // Then
        assertThat(transactionRepository.findByEmail(OWNER)).extracting(TransactionEntity::getStatus, TransactionEntity::getIsin)
                .containsExactly(tuple(TransactionStatus.PROCESSED, OLD));
    }

    @Test
    void performPendingCorporateActions_whenABonusIsAllottedOnANewIsinsFirstDay_givesTheBonusLotTheNewIsin() {
        // Given — 100 ACME bought on 2024-05-20 under the old ISIN; a 1:1 bonus recorded 2024-05-31, allotted 2024-06-01
        registerTheChange();
        holdAcme(LocalDate.of(2024, 5, 20), OLD);
        CorporateActionEntity bonus = action("ACME", CorporateActionType.BONUS);
        bonus.setRatio("1:1");
        corporateActionRepository.save(bonus);

        // When
        perform();

        // Then
        assertThat(portfolioRepository.findByEmail(OWNER)).extracting(AssetEntity::getCorporateActionType, AssetEntity::getIsin)
                .containsExactlyInAnyOrder(tuple(null, OLD),
                        tuple(CorporateActionType.BONUS, NEW));
        assertThat(transactionRepository.findByEmail(OWNER)).filteredOn(txn -> txn.getCorporateActionType() == CorporateActionType.BONUS)
                .extracting(TransactionEntity::getIsin).containsExactly(NEW);
    }

    @Test
    void performPendingCorporateActions_whenTheDemergedCodeHasNoIsin_isRefusedAndAppliesNothing() {
        // Given — 100 ACME held; a 1:1 demerger into ACMENEW, which has no ISIN registered
        register(OLD, "ACME", null, null);
        holdAcme(LocalDate.of(2024, 5, 20), OLD);
        CorporateActionEntity demerger = action("ACME", CorporateActionType.DEMERGER);
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio("1:1");
        detail.setDemergerPriceRatio("80:20");
        detail.setMainStockCode("ACME");
        detail.setMainStockName("ACME Ltd");
        DemergerDetail.DemergerStock demerged = new DemergerDetail.DemergerStock();
        demerged.setStockCode("ACMENEW");
        demerged.setStockName("ACME New Ltd");
        detail.getDemergerStocks().add(demerged);
        demerger.setDemergerDetail(detail);
        corporateActionRepository.save(demerger);

        // When / Then
        assertThatThrownBy(this::perform).isInstanceOf(BadRequestException.class).hasMessageContaining("ACMENEW")
                .hasMessageContaining("2024-06-01");
        assertThat(portfolioRepository.findByEmail(OWNER)).extracting(AssetEntity::getStockCode, AssetEntity::getPrice)
                .containsExactly(tuple("ACME", 100.0));
        assertThat(transactionRepository.findByEmail(OWNER)).hasSize(1);
        assertThat(lastlyPerformedCorporateActionRepo.findAll()).isEmpty();
    }

    @Test
    void runbookFill_whenRunTwice_fillsEachSecurityRowWithOneIsinInForceOnceAndThenChangesNothing() throws Exception {
        // Given — rows stored before W-522: ACME's trade on the old ISIN's last day, its lot on the new one's first, a sale outcome
        // two days later; an FD; a code nobody registered
        registerTheChange();
        transactionRepository.save(storedTrade("ACME", AssetType.EQUITY, LAST_OLD_DAY));
        transactionRepository.save(storedTrade("DEPOSIT", AssetType.FD, LAST_OLD_DAY));
        transactionRepository.save(storedTrade("NOISIN", AssetType.EQUITY, LAST_OLD_DAY));
        AssetEntity lot = new AssetEntity();
        lot.setEmail(OWNER);
        lot.setAccountHolderId(ownHolderId(OWNER));
        lot.setStockCode("ACME");
        lot.setAssetType(AssetType.EQUITY);
        lot.setTransactionDate(FIRST_NEW_DAY);
        portfolioRepository.save(lot);
        TradeOutcomeEntity outcome = new TradeOutcomeEntity();
        outcome.setEmail(OWNER);
        outcome.setAccountHolderId(ownHolderId(OWNER));
        outcome.setStockCode("ACME");
        outcome.setAssetType(AssetType.EQUITY);
        outcome.setSellDate(LocalDate.of(2024, 6, 3));
        tradeOutcomeRepository.save(outcome);

        // When
        List<Integer> first = runTheFill();
        List<Integer> second = runTheFill();

        // Then — one row per table filled, then none
        assertThat(first).containsExactly(1, 1, 1);
        assertThat(second).containsExactly(0, 0, 0);
        assertThat(transactionRepository.findByEmail(OWNER)).extracting(TransactionEntity::getStockCode, TransactionEntity::getIsin)
                .containsExactlyInAnyOrder(tuple("ACME", OLD),
                        tuple("DEPOSIT", null), tuple("NOISIN", null));
        assertThat(portfolioRepository.findByEmail(OWNER)).extracting(AssetEntity::getIsin).containsExactly(NEW);
        assertThat(tradeOutcomeRepository.findByEmail(OWNER)).extracting(TradeOutcomeEntity::getIsin).containsExactly(NEW);
    }

    /** Runbook §1.39's fill as the owner runs it, each statement's row count in order. */
    private List<Integer> runTheFill() throws IOException, SQLException {
        Matcher fill = FILL.matcher(Files.readString(RUNBOOK));
        assertThat(fill.find()).as("runbook §1.39's ISINFILL block").isTrue();
        List<Integer> counts = new ArrayList<>();
        try (Connection connection = postgresDataSource.getConnection(); Statement statement = connection.createStatement()) {
            String schema = connection.getSchema();
            statement.execute("SET search_path TO portfolio");
            try {
                for (String update : Arrays.stream(fill.group(1).split(";")).map(String::strip).filter(sql -> !sql.isEmpty()).toList()) {
                    counts.add(statement.executeUpdate(update));
                }
            } finally {
                // The connection goes back to the pool: RESET would leave it in public, the server's default, not the pool's
                // wealthlens, and the next test drawing it would read the wrong schema (FlywaySchemaBaselineIntegrationTest)
                connection.setSchema(schema);
            }
            assertThat(connection.getSchema()).as("the pooled connection's schema, given back").isEqualTo(schema);
        }
        return counts;
    }

    private TransactionEntity storedTrade(String stockCode, AssetType assetType, LocalDate day) {
        TransactionEntity trade = new TransactionEntity();
        trade.setEmail(OWNER);
        trade.setAccountHolderId(ownHolderId(OWNER));
        trade.setStockCode(stockCode);
        trade.setAssetType(assetType);
        trade.setTransactionType(TransactionType.BUY);
        trade.setTransactionDate(day);
        return trade;
    }

    private void holdAcme(LocalDate bought, String isin) {
        AssetEntity lot = new AssetEntity();
        lot.setEmail(OWNER);
        lot.setAccountHolderId(ownHolderId(OWNER));
        lot.setStockCode("ACME");
        lot.setStockName("ACME Ltd");
        lot.setIsin(isin);
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setAssetType(AssetType.EQUITY);
        lot.setQuantity(100.0);
        lot.setPrice(100.0);
        lot.setTransactionDate(bought);
        lot.setTransactionType(TransactionType.BUY);
        portfolioRepository.save(lot);
        TransactionEntity buy = storedTrade("ACME", AssetType.EQUITY, bought);
        buy.setStockName("ACME Ltd");
        buy.setIsin(isin);
        buy.setBrokerName(BrokerName.ZERODHA);
        buy.setQuantity(100.0);
        buy.setPrice(100.0);
        transactionRepository.save(buy);
    }

    /** Recorded 2024-05-31, ex the same day, allotted 2024-06-01: the new ISIN's first day. */
    private static CorporateActionEntity action(String stockCode, CorporateActionType type) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode(stockCode);
        action.setStockName(stockCode + " Ltd");
        action.setType(type);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(LAST_OLD_DAY);
        action.setExDate(LAST_OLD_DAY);
        action.setAllotmentDate(FIRST_NEW_DAY);
        action.setPriority(1);
        return action;
    }

    private void perform() {
        corporateActionService.performPendingCorporateActions(OWNER, new CorporateActionPerformDto("APRIL", 2024, BrokerName.ZERODHA), false);
    }

    private void registerTheChange() {
        register(OLD, "ACME", null, LAST_OLD_DAY);
        register(NEW, "ACME", FIRST_NEW_DAY, null);
    }

    private void register(String isin, String stockCode, LocalDate validFrom, LocalDate validTo) {
        instrumentAliasService.register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null, isin, stockCode, validFrom,
                validTo)));
    }

    private ValidatableResponse trade(Map<String, Object> body) {
        return given().header("Authorization", "Bearer " + generateToken(OWNER)).contentType(ContentType.JSON).body(body)
                .post(TRADE_ROUTE).then();
    }

    /** Through {@link HttpClient}: a RestAssured GET throws inside its Groovy dispatch in this suite. */
    private HttpResponse<String> get(String route) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port + route))
                    .header("Authorization", "Bearer " + generateToken(OWNER)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static Map<String, Object> buy(String stockCode, String day) {
        return trade(stockCode, "BUY", day, 10);
    }

    private static Map<String, Object> fixedDeposit() {
        Map<String, Object> deposit = trade("DEPOSIT", "BUY", "2024-05-31", 1);
        deposit.put("assetType", "FD");
        deposit.put("exchangeName", "OFF_EXCHANGE");
        return deposit;
    }

    private static Map<String, Object> trade(String stockCode, String side, String day, double quantity) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode + " Ltd");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("transactionType", side);
        body.put("transactionDate", day);
        body.put("price", 100.0);
        body.put("quantity", quantity);
        return body;
    }
}
