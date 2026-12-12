package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

/**
 * A trade takes its holding key's lock before it writes (W-547): while another transaction holds the key, the trade waits on it
 * in PostgreSQL, and goes on once that transaction ends. Seen in {@code pg_locks} rather than by timing, so a slow machine cannot
 * make it pass or fail.
 */
class HoldingKeyLockIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "key-lock@example.com";
    private static final Duration PATIENCE = Duration.ofSeconds(15);

    @Autowired
    private HoldingKeyLock holdingKeyLock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    @Test
    void trade_whenAnotherTransactionHoldsItsKey_waitsForItThenRecords() throws Exception {
        // Given — another transaction holds INFY's key for the own holder at Zerodha
        HoldingKey key = new HoldingKey(EMAIL, "INFY", BrokerName.ZERODHA, ownHolderId(EMAIL));
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> {
                    holdingKeyLock.holdFor(key);
                    held.countDown();
                    awaitQuietly(release);
                }));
        assertThat(held.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isTrue();

        // When — a buy of that key
        CompletableFuture<ResponseEntity<String>> bought = CompletableFuture.supplyAsync(() -> buy(key.accountHolderId()));

        // Then — it waits on the advisory lock, writes nothing meanwhile, and records once the key is released
        assertThat(advisoryLockAwaited()).as("a trade waiting on the key's advisory lock").isTrue();
        assertThat(bought).isNotDone();
        assertThat(portfolioRepository.findByEmail(EMAIL)).isEmpty();
        release.countDown();
        holder.get(PATIENCE.toSeconds(), TimeUnit.SECONDS);
        ResponseEntity<String> answer = bought.get(PATIENCE.toSeconds(), TimeUnit.SECONDS);
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        assertThat(portfolioRepository.findByEmail(EMAIL).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(10.0);
    }

    private boolean advisoryLockAwaited() throws InterruptedException {
        Instant giveUp = Instant.now().plus(PATIENCE);
        while (Instant.now().isBefore(giveUp)) {
            Integer waiting = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted", Integer.class);
            if (waiting != null && waiting > 0) {
                return true;
            }
            Thread.sleep(50);
        }
        return false;
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            assertThat(latch.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while holding the key", interrupted);
        }
    }

    private ResponseEntity<String> buy(String holderId) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", holderId);
        body.put("transactionType", "BUY");
        body.put("price", 1000);
        body.put("quantity", 10);
        body.put("transactionDate", "2024-01-01");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL, "USER"));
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
