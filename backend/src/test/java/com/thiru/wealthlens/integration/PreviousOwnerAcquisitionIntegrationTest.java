package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.node.CapitalGainsNode;
import com.thiru.wealthlens.taxengine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.taxengine.pipeline.NodeResult;
import com.thiru.wealthlens.taxengine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.pack.RulePack;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.taxengine.test.LockedInstruments;
import com.thiru.wealthlens.taxengine.test.NodeHarness;
import com.thiru.wealthlens.taxplanning.portfolio.CapitalGainsAdapter;
import io.restassured.RestAssured;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

/**
 * End-to-end tests for {@code previousOwnerAcquisition} on movements, sales and TY 2026-27 capital gains (W-582,
 * D-1491, D-1492): tests 7, 8 and 9.
 */
class PreviousOwnerAcquisitionIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "prev-owner@example.com";
    private static final String MOVEMENTS = "/api/v1/me/portfolio/movements";
    private static final String TRADE_V2 = "/api/v1/me/portfolio/transaction/v2";
    private static final CapitalGainsPart LONG_TERM_LISTED_EQUITY = new CapitalGainsPart("LONG_TERM_LISTED_EQUITY");

    @Autowired
    private CapitalGainsAdapter capitalGainsAdapter;

    @BeforeEach
    void registerInfyIsin() {
        registerIsins("INFY");
    }

    @Test
    void record_whenOpeningPositionWithPurchaseCarriesPreviousOwnerAcquisition_answers400NamingTheField() {
        // Given — test 7: OPENING_POSITION with PURCHASE plus previousOwnerAcquisition
        Map<String, Object> body = opening("PURCHASE", "ON_EXCHANGE");

        // When
        ResponseEntity<String> response = post(MOVEMENTS, body);

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(400);
        assertThat(response.getBody()).contains("previousOwnerAcquisition");
    }

    @Test
    void record_whenFamilyTransferCarriesOnExchange_placesSaleInListedEquityPart() {
        // Given — test 8: FAMILY_TRANSFER with ON_EXCHANGE, acquired 2019-06-03, sold 2026-08-10 on NSE
        Map<String, Object> body = new HashMap<>();
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("isin", isinFor("INFY"));
        body.put("direction", "CREDIT");
        body.put("reasonCode", "FAMILY_TRANSFER");
        body.put("quantity", 10.0);
        body.put("movementDate", "2024-04-01");
        body.put("unitCost", 100.0);
        body.put("previousOwnerAcquisitionDate", "2019-06-03");
        body.put("previousOwnerAcquisition", "ON_EXCHANGE");
        assertThat(post(MOVEMENTS, body).getStatusCode().value()).isEqualTo(201);

        // When — sell on NSE 2026-08-10 and compute TY 2026-27 capital gains
        sell("2026-08-10", 10, 200);
        CapitalGainsHead head = compute2026CapitalGains();

        // Then
        List<TradeOutcomeEntity> outcomes = tradeOutcomeRepository.findByEmail(OWNER);
        assertThat(outcomes).singleElement()
                .satisfies(row -> assertThat(row.getPreviousOwnerAcquisition()).isEqualTo(PreviousOwnerAcquisition.ON_EXCHANGE));
        assertThat(head.part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("1000"));
    }

    @Test
    void record_whenWillOpeningCarriesAllotment_placesSaleInListedEquityPart() {
        // Given — test 9: OPENING_POSITION with WILL and ALLOTMENT, acquired 2019-06-03, sold 2026-08-10 on NSE
        Map<String, Object> body = opening("WILL", "ALLOTMENT");
        assertThat(post(MOVEMENTS, body).getStatusCode().value()).isEqualTo(201);

        // When — sell on NSE 2026-08-10 and compute TY 2026-27 capital gains
        sell("2026-08-10", 10, 200);
        CapitalGainsHead head = compute2026CapitalGains();

        // Then
        List<TradeOutcomeEntity> outcomes = tradeOutcomeRepository.findByEmail(OWNER);
        assertThat(outcomes).singleElement()
                .satisfies(row -> assertThat(row.getPreviousOwnerAcquisition()).isEqualTo(PreviousOwnerAcquisition.ALLOTMENT));
        assertThat(head.part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("1000"));
    }

    private Map<String, Object> opening(String acquisitionMode, String previousOwnerAcquisition) {
        Map<String, Object> body = new HashMap<>();
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("isin", isinFor("INFY"));
        body.put("direction", "CREDIT");
        body.put("reasonCode", "OPENING_POSITION");
        body.put("quantity", 10.0);
        body.put("movementDate", "2024-04-01");
        body.put("totalCost", 1000.0);
        body.put("acquisitionDate", "2019-06-03");
        body.put("acquisitionDateBound", "EXACT");
        body.put("acquisitionMode", acquisitionMode);
        body.put("openingSource", "HAND");
        body.put("previousOwnerAcquisition", previousOwnerAcquisition);
        return body;
    }

    private void sell(String date, double quantity, double price) {
        Map<String, Object> body = Map.of(
                "stockCode", "INFY",
                "stockName", "Infosys",
                "brokerName", "ZERODHA",
                "assetType", "EQUITY",
                "exchangeName", "NSE",
                "transactionType", "SELL",
                "transactionDate", date,
                "quantity", quantity,
                "price", price,
                "segment", "DELIVERY");
        ResponseEntity<String> response = post(TRADE_V2, body);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
    }

    private CapitalGainsHead compute2026CapitalGains() {
        TaxYearId taxYear = TaxYearId.of(2026);
        CapitalGainsInput input = capitalGainsAdapter.inputFor(OWNER, ownTrades(OWNER), taxYear);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs engineInputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), input, plain.filing());
        NodeResult result = NodeHarness.with(pack).regime(plain.regime()).inputs(engineInputs).run(new CapitalGainsNode());
        return (CapitalGainsHead) result.value();
    }

    private ResponseEntity<String> post(String path, Object body) {
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
    }
}
