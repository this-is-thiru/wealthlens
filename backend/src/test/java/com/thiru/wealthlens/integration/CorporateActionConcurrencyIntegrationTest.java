package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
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
 * A perform and a trade on the same ex-date, run together (W-540e3 E5): the trade's intake applies the due action first (action
 * lock, then its key), the manual perform takes the same action lock, so PostgreSQL serialises them and the retry reruns the loser.
 * Neither answers 500.
 */
class CorporateActionConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "ca-concurrency@example.com";

    @Autowired
    private CorporateActionService corporateActionService;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void performAndTrade_whenRunTogether_bothCompleteOnce() throws Exception {
        // Given — 10 held from 1 Jan; a 2:1 split with ex-date 1 Feb
        assertThat(trade("BUY", 10, 1000, "2024-01-01").getStatusCode().value()).isEqualTo(200);
        CorporateActionEntity split = split();

        // When — a manual perform and a sale of 20 on the ex-date run together
        CompletableFuture<Integer> performed = CompletableFuture.supplyAsync(() -> {
            corporateActionService.performPendingCorporateAction(EMAIL, split, BrokerName.ZERODHA);
            return 200;
        });
        CompletableFuture<Integer> sold = CompletableFuture.supplyAsync(
                () -> trade("SELL", 20, 1100, "2024-02-01").getStatusCode().value());

        // Then — neither answers 500, one ledger row for the split, and the 20 post-split shares sold out
        assertThat(performed.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(sold.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(appliedCorporateActionRepository.findByEmail(EMAIL)).hasSize(1);
        assertThat(portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> lot.getQuantity() != 0)).isEmpty();
    }

    private CorporateActionEntity split() {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("INFY");
        split.setStockName("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2024, 2, 1));
        split.setExDate(LocalDate.of(2024, 2, 1));
        split.setRatio("2:1");
        split.setPriority(1);
        return corporateActionRepository.save(split);
    }

    private ResponseEntity<String> trade(String side, double quantity, double price, String date) {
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
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/portfolio/transaction/v2"),
                HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }
}
