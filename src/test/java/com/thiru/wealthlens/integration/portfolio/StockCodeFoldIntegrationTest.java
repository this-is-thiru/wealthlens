package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentFundSharesEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentFundSharesRepository;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W-532: one instrument entered under two codes is folded into the code it keeps — every row moves as a recorded rename moves it,
 * but no corporate action is stored or copied. Expected values are worked by hand in each test's Given.
 */
class StockCodeFoldIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "fold-owner@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private InstrumentAliasRepository instrumentAliasRepository;

    @Autowired
    private InstrumentFundSharesRepository instrumentFundSharesRepository;

    @Autowired
    private InstrumentRepository instrumentRepository;

    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("FOLDA", "FOLDB");
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(OWNER, role));
        return exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private void trade(String stockCode, String type, double quantity, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("price", 100.0);
        body.put("quantity", quantity);
        body.put("transactionType", type);
        body.put("transactionDate", date);
        ResponseEntity<String> response = call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", "USER", body);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
    }

    private ResponseEntity<String> fold(String stockCode, String toStockCode, String role) {
        return call(HttpMethod.POST, "/api/v1/admin/portfolio/stock-codes/" + stockCode + "/fold", role,
                Map.of("toStockCode", toStockCode, "toStockName", "Fold Alpha"));
    }

    private ResponseEntity<String> preview(String stockCode, String role) {
        return call(HttpMethod.POST, "/api/v1/admin/portfolio/stock-codes/" + stockCode + "/fold/preview", role,
                Map.of("toStockCode", "FOLDA", "toStockName", "Fold Alpha"));
    }

    /** B's rows were stored before W-522 and its code never registered: the case a fold exists for. */
    private void forgetTheIsinOf(String stockCode) {
        instrumentAliasRepository.deleteAll(instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, stockCode));
    }

    private void stateKind(String stockCode, String kind) {
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET asset_type = 'EQUITY', kind = ? WHERE stock_code = ?",
                kind, stockCode);
    }

    private void addSymbol(String stockCode, String value) {
        InstrumentAliasEntity alias = new InstrumentAliasEntity();
        alias.setKind(InstrumentAliasKind.BROKER_SYMBOL);
        alias.setBrokerName(BrokerName.ZERODHA);
        alias.setValue(value);
        alias.setStockCode(stockCode);
        instrumentAliasRepository.save(alias);
    }

    private CorporateActionEntity splitOf(String stockCode) {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode(stockCode);
        split.setStockName(stockCode);
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRatio("2:1");
        split.setRecordDate(LocalDate.of(2023, 6, 1));
        split.setExDate(LocalDate.of(2023, 6, 1));
        return corporateActionRepository.save(split);
    }

    private void addGuard(CorporateActionEntity action) {
        saveAppliedAction(OWNER, action, BrokerName.ZERODHA);
    }

    private void addFundShares(String stockCode) {
        InstrumentFundSharesEntity shares = new InstrumentFundSharesEntity();
        shares.setStockCode(stockCode);
        shares.setTaxYear("2025-26");
        shares.setListedEquityBasisPoints(10_000);
        instrumentFundSharesRepository.save(shares);
    }

    private long chargesOf(String stockCode) {
        return userChargeRepository.findAll().stream().filter(charge -> stockCode.equals(charge.getStockCode())).count();
    }

    private static Map<String, Integer> counts(ResponseEntity<String> response) {
        JsonNode body = JSON.readTree(response.getBody());
        Map<String, Integer> counts = new HashMap<>();
        for (String field : List.of("lots", "transactions", "heldTrades", "saleOutcomes", "aliases", "fundShares",
                "chargeProfiles", "recordedCharges", "corporateActions", "guards", "securityMovements", "custodyTransfers")) {
            counts.put(field, body.get(field).asInt());
        }
        return counts;
    }

    private static String detail(ResponseEntity<String> response) {
        return JSON.readTree(response.getBody()).get("detail").asString();
    }

    @Test
    void fold_whenOneInstrumentHasTwoCodes_movesEveryRowWithoutACorporateActionAndASecondRunMovesNothing() {
        // Given -- FOLDB: buy 10 (2024-01-10), sell 3 (2024-01-20), buy 5 (2024-03-01) = lots of 7 and 5, three transactions,
        // one sale outcome, three recorded charges; a Zerodha symbol, a split and its guard name FOLDB; its ISIN was never
        // registered. FOLDA: buy 4 (2024-02-01), one lot.
        trade("FOLDB", "BUY", 10, "2024-01-10");
        trade("FOLDB", "SELL", 3, "2024-01-20");
        trade("FOLDB", "BUY", 5, "2024-03-01");
        trade("FOLDA", "BUY", 4, "2024-02-01");
        forgetTheIsinOf("FOLDB");
        addSymbol("FOLDB", "FOLDB-EQ");
        CorporateActionEntity split = splitOf("FOLDB");
        addGuard(split);
        stateKind("FOLDB", "COMPANY_SHARE");
        assertThat(chargesOf("FOLDB")).isEqualTo(3);

        // When
        ResponseEntity<String> first = fold("FOLDB", "FOLDA", "SUPER_USER");
        ResponseEntity<String> second = fold("FOLDB", "FOLDA", "SUPER_USER");

        // Then -- what moved, place by place; the second run finds nothing left under FOLDB
        assertThat(first.getStatusCode().value()).as(first.getBody()).isEqualTo(200);
        assertThat(counts(first)).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(Map.entry("lots", 2), Map.entry("transactions", 3),
                Map.entry("heldTrades", 0), Map.entry("saleOutcomes", 1), Map.entry("aliases", 1), Map.entry("fundShares", 0),
                Map.entry("chargeProfiles", 0), Map.entry("recordedCharges", 3),
                Map.entry("corporateActions", 1), Map.entry("guards", 1), Map.entry("securityMovements", 0),
                Map.entry("custodyTransfers", 0)));
        assertThat(second.getStatusCode().value()).as(second.getBody()).isEqualTo(200);
        assertThat(counts(second).values()).containsOnly(0);
        assertThat(instrumentRepository.findAll()).singleElement().satisfies(kept -> {
            assertThat(kept.getStockCode()).isEqualTo("FOLDA");
            assertThat(kept.getKind()).isEqualTo(InstrumentKind.COMPANY_SHARE);
        });
        // FOLDA holds 7 + 5 + 4 = 16 in three lots; the two moved lots carry the name given, its own keeps its own
        assertThat(portfolioRepository.findByStockCode("FOLDB")).isEmpty();
        List<AssetEntity> lots = portfolioRepository.findByStockCode("FOLDA");
        assertThat(lots).hasSize(3);
        assertThat(lots.stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(16.0);
        assertThat(lots).filteredOn(lot -> "Fold Alpha".equals(lot.getStockName())).hasSize(2);
        assertThat(transactionRepository.findByStockCode("FOLDB")).isEmpty();
        assertThat(transactionRepository.findByStockCode("FOLDA")).hasSize(4);
        assertThat(tradeOutcomeRepository.findAll()).singleElement().satisfies(outcome -> assertThat(outcome.getStockCode()).isEqualTo("FOLDA"));
        assertThat(chargesOf("FOLDB")).isZero();
        assertThat(chargesOf("FOLDA")).isEqualTo(4);
        assertThat(instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.BROKER_SYMBOL, "FOLDA")).singleElement()
                .satisfies(alias -> assertThat(alias.getValue()).isEqualTo("FOLDB-EQ"));
        assertThat(corporateActionRepository.findById(split.getId()).orElseThrow().getStockCode()).isEqualTo("FOLDA");
        assertThat(appliedCorporateActionRepository.findAll()).singleElement()
                .satisfies(guard -> assertThat(guard.getStockCode()).isEqualTo("FOLDA"));
        // nothing happened to the instrument: no rename stored, none copied onto a lot or a transaction
        assertThat(corporateActionRepository.findByType(CorporateActionType.NAME_OR_SYMBOL_CHANGE)).isEmpty();
        assertThat(lots).allSatisfy(lot -> assertThat(lot.getCorporateActions())
                .noneMatch(action -> action.getType() == CorporateActionType.NAME_OR_SYMBOL_CHANGE));
        assertThat(transactionRepository.findByStockCode("FOLDA")).allSatisfy(transaction -> assertThat(transaction.getCorporateActions())
                .noneMatch(action -> action.getType() == CorporateActionType.NAME_OR_SYMBOL_CHANGE));
    }

    @Test
    void preview_whenTheFoldWouldBeDone_countsWhatItMovesAndMovesNothing() {
        // Given — FOLDB: buy 10, sell 3 = one lot, two transactions, one sale, two recorded charges
        trade("FOLDB", "BUY", 10, "2024-01-10");
        trade("FOLDB", "SELL", 3, "2024-01-20");
        forgetTheIsinOf("FOLDB");
        addSymbol("FOLDB", "FOLDB-EQ");

        // When
        ResponseEntity<String> preview = preview("FOLDB", "SUPER_USER");

        // Then
        assertThat(preview.getStatusCode().value()).as(preview.getBody()).isEqualTo(200);
        assertThat(counts(preview)).containsEntry("lots", 1).containsEntry("transactions", 2).containsEntry("saleOutcomes", 1)
                .containsEntry("aliases", 1).containsEntry("recordedCharges", 2);
        assertThat(portfolioRepository.findByStockCode("FOLDA")).isEmpty();
        assertThat(portfolioRepository.findByStockCode("FOLDB")).hasSize(1);
        assertThat(transactionRepository.findByStockCode("FOLDB")).hasSize(2);
        assertThat(chargesOf("FOLDB")).isEqualTo(2);
        assertThat(instrumentRepository.findAll()).extracting("stockCode").contains("FOLDA", "FOLDB");
        assertThat(counts(fold("FOLDB", "FOLDA", "SUPER_USER"))).isEqualTo(counts(preview));
    }

    @Test
    void preview_whenTheFoldWouldBeRefused_isRefusedInTheSameWords() {
        // Given — both codes registered, each with its ISIN
        trade("FOLDB", "BUY", 2, "2024-01-10");

        // When
        ResponseEntity<String> preview = preview("FOLDB", "SUPER_USER");

        // Then
        assertThat(preview.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(preview)).isEqualTo(detail(fold("FOLDB", "FOLDA", "SUPER_USER")));
        assertThat(refusal(preview)).isEqualTo(refusal(fold("FOLDB", "FOLDA", "SUPER_USER")));
        assertThat(preview("FOLDB", "USER").getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void fold_whenAMovementNamesTheOldCode_movesItAndKeepsItsLotAndCountsIt() {
        // Given — an IPO credit of 10 FOLDB; its ISIN was never registered, so FOLDB can fold into FOLDA (W-574)
        forgetTheIsinOf("FOLDB");
        Map<String, Object> movement = new HashMap<>();
        movement.put("brokerName", "ZERODHA");
        movement.put("assetType", "EQUITY");
        movement.put("stockCode", "FOLDB");
        movement.put("stockName", "Fold Beta");
        movement.put("isin", isinFor("FOLDB"));
        movement.put("direction", "CREDIT");
        movement.put("reasonCode", "IPO_CREDIT");
        movement.put("quantity", 10.0);
        movement.put("movementDate", "2024-01-05");
        movement.put("unitCost", 100.0);
        ResponseEntity<String> posted = call(HttpMethod.POST, "/api/v1/me/portfolio/movements", "USER", movement);
        assertThat(posted.getStatusCode().value()).as(posted.getBody()).isEqualTo(201);

        // When
        ResponseEntity<String> folded = fold("FOLDB", "FOLDA", "SUPER_USER");

        // Then — the movement moved and counted, and the lot is still there
        assertThat(folded.getStatusCode().value()).as(folded.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(folded.getBody()).get("securityMovements").asInt()).isEqualTo(1);
        assertThat(securityMovementRepository.findAll()).singleElement()
                .satisfies(row -> assertThat(row.getStockCode()).isEqualTo("FOLDA"));
        assertThat(portfolioRepository.findByStockCode("FOLDA")).singleElement()
                .satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(10.0));
    }

    @Test
    void fold_whenTheCodeIsTheKeptCode_refusesIt() {
        // When
        ResponseEntity<String> response = fold("FOLDA", "FOLDA", "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("FOLDA cannot be folded into itself");
        assertThat(refusal(response).get("reason").asString()).isEqualTo("SAME_STOCK");
    }

    @Test
    void fold_whenBothCodesHaveAnIsin_refusesAndMovesNothing() {
        // Given -- both codes registered (each has its ISIN), one lot under FOLDB
        trade("FOLDB", "BUY", 2, "2024-01-10");

        // When
        ResponseEntity<String> response = fold("FOLDB", "FOLDA", "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("FOLDB cannot be folded into FOLDA: both have an ISIN registered, and the kept code"
                + " would hold two; remove one before folding");
        assertThat(refusal(response).get("reason").asString()).isEqualTo("BOTH_HAVE_ISIN");
        assertThat(refusal(response).get("toStockCode").asString()).isEqualTo("FOLDA");
        assertThat(portfolioRepository.findByStockCode("FOLDB")).hasSize(1);
    }

    @Test
    void fold_whenBothCodesHaveFundSharesForAYear_refusesAndMovesNothing() {
        // Given -- one lot under FOLDB, whose ISIN was never registered; 2025-26's shares on both codes
        trade("FOLDB", "BUY", 2, "2024-01-10");
        forgetTheIsinOf("FOLDB");
        addFundShares("FOLDB");
        addFundShares("FOLDA");

        // When
        ResponseEntity<String> response = fold("FOLDB", "FOLDA", "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).startsWith("FOLDB cannot become FOLDA: both have fund shares for");
        assertThat(refusal(response).get("reason").asString()).isEqualTo("BOTH_HAVE_FUND_SHARES");
        assertThat(refusal(response).get("taxYears")).hasSize(1);
        assertThat(portfolioRepository.findByStockCode("FOLDB")).hasSize(1);
    }

    @Test
    void fold_whenTheTwoCodesAreOfDifferentKinds_refusesAndMovesNothing() {
        // Given -- one lot under FOLDB, whose ISIN was never registered
        trade("FOLDB", "BUY", 2, "2024-01-10");
        forgetTheIsinOf("FOLDB");
        stateKind("FOLDB", "REIT");
        stateKind("FOLDA", "COMPANY_SHARE");

        // When
        ResponseEntity<String> response = fold("FOLDB", "FOLDA", "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("FOLDB cannot become FOLDA: one is on file as REIT, the other as COMPANY_SHARE,"
                + " and one would be lost; correct the wrong one first");
        assertThat(refusal(response).get("reason").asString()).isEqualTo("FACTS_DIFFER");
        assertThat(portfolioRepository.findByStockCode("FOLDB")).hasSize(1);
    }

    @Test
    void fold_whenTheCallerIsNotTheOwner_isForbidden() {
        // When
        ResponseEntity<String> response = fold("FOLDB", "FOLDA", "USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    private static JsonNode refusal(ResponseEntity<String> response) {
        return JSON.readTree(response.getBody()).get("refusal");
    }
}
