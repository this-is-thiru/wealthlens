package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Nothing waits for a corporate action (W-540d3c): a split due before a trade is applied first, and a trade dated before a split
 * already applied rebuilds its key, or is refused naming the split when the key cannot be rebuilt. Every case: 10 bought at
 * ₹1,000 on 2024-01-01 and a 2:1 split recorded 2024-02-01 (plans/W-540d3c.md (tag docs-history-m6), probe P1 – P4). No rate cards, so no charge.
 */
class NothingWaitsIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "nothing-waits@example.com";
    private static final String YEAR = "2023-2024";
    private static final String APPLIED_FIRST = "; applied first: STOCK_SPLIT 2024-02-01";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CorporateActionService corporateActionService;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    @Test
    void trade_whenASaleFollowsAnUnperformedSplit_appliesTheSplitFirst() {
        // Given
        bought();
        split();

        // When — 5 sold at ₹600 on 10 Feb, after the split's record date
        ResponseEntity<String> sold = trade("SELL", 5, 600, "2024-02-10", ownHolderId(EMAIL));

        // Then — split first: 20 at ₹500; 5 sold → 15 held, gain 5 × (600 − 500) = ₹500; nothing pending
        assertThat(ok(sold)).isEqualTo("Stock sell updated in portfolio and profit and loss updated in profit and loss"
                + APPLIED_FIRST);
        assertThat(held(ownHolderId(EMAIL))).isEqualTo(15.0);
        assertMoney(500.0, delivery(profitAndLoss()).get("profit").asDouble());
        assertThat(pendingTradeRepository.findAll()).isEmpty();
    }

    @Test
    void trade_whenASaleExceedsTheHoldingBeforeTheSplit_isRecordedAfterIt() {
        // Given
        bought();
        split();

        // When — 15 sold: more than the 10 held before the split, refused or held back before W-540d3c
        ResponseEntity<String> sold = trade("SELL", 15, 600, "2024-02-10", ownHolderId(EMAIL));

        // Then — 20 − 15 = 5
        assertThat(ok(sold)).endsWith(APPLIED_FIRST);
        assertThat(held(ownHolderId(EMAIL))).isEqualTo(5.0);
    }

    @Test
    void trade_whenTheKeyHoldsAV1EraTrade_stillAppliesTheSplitFirst() {
        // Given — the buy names no flow, as every trade stored before W-283a1 does, so the rebuild refuses the key
        bought();
        flowless();
        split();

        // When
        ResponseEntity<String> sold = trade("SELL", 5, 600, "2024-02-10", ownHolderId(EMAIL));

        // Then — the apply in order gives 20 − 5 = 15 (waiting switched off without it left 10)
        assertThat(ok(sold)).endsWith(APPLIED_FIRST);
        assertThat(held(ownHolderId(EMAIL))).isEqualTo(15.0);
    }

    @Test
    void trade_whenABuyIsBeforeAPerformedSplit_rebuildsTheKeyToTakeIt() {
        // Given — the split performed: 20 at ₹500
        bought();
        corporateActionService.performPendingCorporateAction(EMAIL, split(), BrokerName.ZERODHA);

        // When — 5 bought at ₹600 on 15 Jan, before the split, and later than the key's other trades
        ResponseEntity<String> bought = trade("BUY", 5, 600, "2024-01-15", ownHolderId(EMAIL));

        // Then — (10 + 5) × 2 = 30: the new lot is split too, 10 at ₹300 (it was 25 before W-540d3c)
        assertThat(ok(bought)).isEqualTo("Stock buy added to portfolio");
        assertThat(held(ownHolderId(EMAIL))).isEqualTo(30.0);
        assertThat(lot(ownHolderId(EMAIL), LocalDate.of(2024, 1, 15)).getQuantity()).isEqualTo(10.0);
        assertMoney(300.0, lot(ownHolderId(EMAIL), LocalDate.of(2024, 1, 15)).getPrice());
    }

    @Test
    void trade_whenABuyIsBeforeAPerformedSplitOnAV1EraKey_isRefusedNamingTheSplit() {
        // Given — a V1-era key the rebuild refuses; the perform's own apply split it to 20
        bought();
        flowless();
        corporateActionService.performPendingCorporateAction(EMAIL, split(), BrokerName.ZERODHA);

        // When
        ResponseEntity<String> refused = trade("BUY", 5, 600, "2024-01-15", ownHolderId(EMAIL));

        // Then — refused, naming the split, and nothing of it kept
        assertThat(refused.getStatusCode().value()).as(refused.getBody()).isEqualTo(400);
        assertThat(refused.getBody()).contains("STOCK_SPLIT with record date 2024-02-01 is already applied")
                .contains("a trade on 2024-01-15 recorded now would miss it");
        JsonNode refusal = JSON.readTree(refused.getBody()).get("refusal");
        assertThat(refusal.get("reason").asString()).isEqualTo("RECORDED_IN_FIRST_FLOW");
        assertThat(refusal.get("events").size()).isOne();
        assertThat(refusal.at("/events/0/type").asString()).isEqualTo("STOCK_SPLIT");
        assertThat(refusal.at("/events/0/recordDate").asString()).isEqualTo("2024-02-01");
        assertThat(held(ownHolderId(EMAIL))).isEqualTo(20.0);
        assertThat(transactionRepository.findByEmail(EMAIL)).hasSize(1);
    }

    @Test
    void trade_whenAHolderHeldNothingWhenTheSplitWasPerformed_takesItThroughTheLedger() {
        // Given — the own holder's 10 split to 20; the second holder held nothing, so the perform did not name them
        bought();
        corporateActionService.performPendingCorporateAction(EMAIL, split(), BrokerName.ZERODHA);
        String second = holderId(EMAIL, "Second Holder");

        // When — the second holder's 5 at ₹600, dated 15 Jan
        ResponseEntity<String> bought = trade("BUY", 5, 600, "2024-01-15", second);

        // Then — 5 × 2 = 10 at ₹300; the own holder's 20 untouched
        assertThat(ok(bought)).isEqualTo("Stock buy added to portfolio");
        assertThat(held(second)).isEqualTo(10.0);
        assertMoney(300.0, lot(second, LocalDate.of(2024, 1, 15)).getPrice());
        assertThat(held(ownHolderId(EMAIL))).isEqualTo(20.0);
    }

    @Test
    void trade_whenOnlyADividendIsRecordedBeforeIt_appliesNothing() {
        // Given — a dividend is not a split, bonus or demerger: nothing to apply first
        bought();
        CorporateActionEntity dividend = action(CorporateActionType.DIVIDEND);
        corporateActionRepository.save(dividend);

        // When
        ResponseEntity<String> sold = trade("SELL", 5, 1200, "2024-02-10", ownHolderId(EMAIL));

        // Then — 10 − 5 = 5, and the answer names no action
        assertThat(ok(sold)).isEqualTo("Stock sell updated in portfolio and profit and loss updated in profit and loss");
        assertThat(held(ownHolderId(EMAIL))).isEqualTo(5.0);
    }

    @Test
    void trade_whenADueBonusLacksItsAllotmentDate_isRefusedUntilItIsAdded() {
        // Given — a 1:1 bonus due before the sale, recorded without its allotment date (a fact the perform needs)
        bought();
        CorporateActionEntity bonus = action(CorporateActionType.BONUS);
        bonus.setRatio("1:1");
        corporateActionRepository.save(bonus);

        // When
        ResponseEntity<String> refused = trade("SELL", 5, 1200, "2024-02-10", ownHolderId(EMAIL));

        // Then — refused with the perform's own reason; the 10 untouched, nothing pending
        assertThat(refused.getStatusCode().value()).as(refused.getBody()).isEqualTo(400);
        assertThat(refused.getBody()).contains("has no allotment date");
        assertThat(JSON.readTree(refused.getBody()).get("refusal").get("reason").asString()).isEqualTo("ALLOTMENT_DATE_MISSING");
        assertThat(JSON.readTree(refused.getBody()).get("refusal").get("event").get("id").asString()).isEqualTo(bonus.getId());
        assertThat(held(ownHolderId(EMAIL))).isEqualTo(10.0);
        assertThat(pendingTradeRepository.findAll()).isEmpty();
    }

    private void bought() {
        assertThat(ok(trade("BUY", 10, 1000, "2024-01-01", ownHolderId(EMAIL)))).isEqualTo("Stock buy added to portfolio");
    }

    private void flowless() {
        TransactionEntity buy = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow();
        buy.setTradeFlow(null);
        transactionRepository.save(onFile(buy));
    }

    private CorporateActionEntity split() {
        CorporateActionEntity split = action(CorporateActionType.STOCK_SPLIT);
        split.setRatio("2:1");
        return corporateActionRepository.save(split);
    }

    private static CorporateActionEntity action(CorporateActionType type) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("INFY");
        action.setStockName("INFY");
        action.setType(type);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(LocalDate.of(2024, 2, 1));
        action.setExDate(LocalDate.of(2024, 2, 1));
        action.setPriority(1);
        return action;
    }

    private double held(String holderId) {
        return portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> holderId.equals(lot.getAccountHolderId()))
                .mapToDouble(AssetEntity::getQuantity).sum();
    }

    private AssetEntity lot(String holderId, LocalDate bought) {
        return portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> holderId.equals(lot.getAccountHolderId()))
                .filter(lot -> bought.equals(lot.getTransactionDate())).findFirst().orElseThrow();
    }

    private ResponseEntity<String> trade(String side, double quantity, double price, String date, String holderId) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", holderId);
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", body);
    }

    private JsonNode profitAndLoss() {
        String path = "/api/v1/me/portfolio/profit-and-loss?financialYear=" + YEAR + "&accountHolderId=" + ownHolderId(EMAIL);
        return JSON.readTree(ok(call(HttpMethod.GET, path, null)));
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
    }

    private static String ok(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return response.getBody();
    }

    private ResponseEntity<String> call(HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL, "USER"));
        return exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers),
                String.class);
    }
}
