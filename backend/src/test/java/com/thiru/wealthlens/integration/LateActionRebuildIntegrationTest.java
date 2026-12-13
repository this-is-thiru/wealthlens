package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import io.restassured.RestAssured;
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
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Performing an action rebuilds every key it reaches (W-540d3a): the *Late split* — a split recorded after a later sale, so
 * the apply cannot fix it — is corrected by the perform itself, with one correction; a normal action replays to what the apply
 * wrote and writes nothing. No rate cards, so the figures carry no charge.
 */
class LateActionRebuildIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "late-action@example.com";
    private static final String YEAR = "2023-2024";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CorporateActionService corporateActionService;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    @Test
    void perform_whenASplitIsRecordedAfterALaterSale_rebuildsTheKeyAndWritesOneCorrection() {
        // Given: 10 @ 1,000 (1 Jan) and 6 sold @ 520 (1 Mar), before the split is recorded: stored gain 6×520 − 6×1,000 = −2,880
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 6, 520, "2024-03-01");
        assertMoney(-2880.0, delivery(profitAndLoss()).get("profit").asDouble());

        // When: the split (record date 1 Feb) is recorded and performed afterwards
        CorporateActionEntity theSplit = split("2:1", LocalDate.of(2024, 2, 1));
        corporateActionService.performPendingCorporateAction(EMAIL, theSplit, BrokerName.ZERODHA);

        // Then: the replay splits before the sale → gain 6×520 − 6×500 = +120, and 14 are held at ₹500
        assertMoney(120.0, delivery(profitAndLoss()).get("profit").asDouble());
        List<AssetEntity> open = portfolioRepository.findByEmail(EMAIL).stream()
                .filter(lot -> lot.getQuantity() != 0).toList();
        assertThat(open).hasSize(1);
        assertThat(open.get(0).getQuantity()).isEqualTo(14.0);
        assertMoney(500.0, open.get(0).getPrice());
        assertThat(ok(call(HttpMethod.GET, "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild/differences",
                "SUPER_USER", null)).get("content")).isEmpty();

        JsonNode corrections = corrections();
        assertThat(corrections.size()).as(corrections::toString).isEqualTo(1);
        JsonNode correction = corrections.get(0);
        assertThat(correction.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(correction.get("fromDate").asString()).isEqualTo("2024-01-01");
        assertMoney(-2880.0, correction.get("realisedGainBefore").get(YEAR).asDouble());
        assertMoney(120.0, correction.get("realisedGainAfter").get(YEAR).asDouble());

        // And a second perform of the same action changes nothing
        corporateActionService.performPendingCorporateAction(EMAIL, theSplit, BrokerName.ZERODHA);
        assertThat(corrections().size()).isEqualTo(1);
        assertMoney(120.0, delivery(profitAndLoss()).get("profit").asDouble());
    }

    @Test
    void perform_whenTheApplyAlreadyMatchesTheReplay_writesNothing() {
        // Given: 10 bought on 1 Jan, no later trade, so the apply's own split is what the replay reproduces
        trade("BUY", 10, 1000, "2024-01-01");

        // When
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1", LocalDate.of(2024, 2, 1)), BrokerName.ZERODHA);

        // Then: the lot is split by the apply, and the rebuild finds no difference — no correction
        List<AssetEntity> open = portfolioRepository.findByEmail(EMAIL).stream()
                .filter(lot -> lot.getQuantity() != 0).toList();
        assertThat(open).hasSize(1);
        assertThat(open.get(0).getQuantity()).isEqualTo(20.0);
        assertMoney(500.0, open.get(0).getPrice());
        assertThat(corrections().size()).isZero();
    }

    @Test
    void trade_whenABackdatedBuyFallsBeforeAnAppliedExDate_rebuildsIt() {
        // Given — 10 bought 1 Jan, a 2:1 split (ex-date 1 Feb) performed, so 20 are held at ₹500
        trade("BUY", 10, 1000, "2024-01-01");
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1", LocalDate.of(2024, 2, 1)), BrokerName.ZERODHA);

        // When — a buy of 4 dated 20 Jan, before the ex-date, is recorded now
        trade("BUY", 4, 600, "2024-01-20");

        // Then — the late-trade rebuild takes the split: the new lot ends at 8, holding 20 + 8 = 28
        assertMoney(28.0, held());
    }

    @Test
    void trade_whenABackdatedBuyFallsOnTheExDate_doesNotTakeTheSplit() {
        // Given — 10 bought 1 Jan, the same split performed
        trade("BUY", 10, 1000, "2024-01-01");
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1", LocalDate.of(2024, 2, 1)), BrokerName.ZERODHA);

        // When — a buy of 4 dated 1 Feb, on the ex-date, is recorded now
        trade("BUY", 4, 600, "2024-02-01");

        // Then — no rebuild: the new lot stays 4, holding 20 + 4 = 24 (W-540e3 E3)
        assertMoney(24.0, held());
    }

    private double held() {
        return portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> lot.getQuantity() != 0)
                .mapToDouble(AssetEntity::getQuantity).sum();
    }

    private CorporateActionEntity split(String ratio, LocalDate recordDate) {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("INFY");
        split.setStockName("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(recordDate);
        split.setExDate(recordDate);
        split.setRatio(ratio);
        split.setPriority(1);
        return corporateActionRepository.save(split);
    }

    private void trade(String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(EMAIL));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", "USER", body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    private JsonNode profitAndLoss() {
        String path = "/api/v1/me/portfolio/profit-and-loss?financialYear=" + YEAR
                + "&accountHolderId=" + ownHolderId(EMAIL);
        return ok(call(HttpMethod.GET, path, "USER", null));
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
    }

    private JsonNode corrections() {
        ResponseEntity<String> page = call(HttpMethod.GET, "/api/v1/me/portfolio/holding-corrections", "USER", null);
        assertThat(page.getStatusCode().value()).as(page.getBody()).isEqualTo(200);
        return ok(page).get("content");
    }

    private static JsonNode ok(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JSON.readTree(response.getBody());
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL, role));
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
}
