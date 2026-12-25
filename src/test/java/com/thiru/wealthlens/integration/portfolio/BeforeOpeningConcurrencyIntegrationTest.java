package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.service.SecurityMovementService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Forced-order concurrency test for W-603 C2 (D-1463): an opening held open uncommitted in one transaction while a hand buy
 * dated before it passes intake and waits on the key lock in another; once the opening commits, the buy's re-check under the
 * key lock refuses it with 400 and leaves the holding at 10.
 */
class BeforeOpeningConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "before-opening-race@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private SecurityMovementService movements;

    @Autowired
    private JdbcTemplate jdbc;

    private String holder;

    @BeforeEach
    void setUp() {
        registerIsins("INFY");
        putOnFile("INFY", AssetType.EQUITY);
        holder = holderId(EMAIL, "Holder");
    }

    @Test
    void handBuy_whenOpeningCommitsWhileTradeWaitsOnKeyLock_refusesWith400AndHoldingStays10() throws Exception {
        try (var executor = Executors.newSingleThreadExecutor()) {
            AtomicReference<Future<ResponseSpec>> buy = new AtomicReference<>();
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                movements.record(USER, new SecurityMovementRequest(
                        holder, BrokerName.ZERODHA, AssetType.EQUITY, "INFY", "Infosys", isinFor("INFY"),
                        MovementDirection.CREDIT, MovementReasonCode.OPENING_POSITION, 10.0, LocalDate.of(2025, 12, 10),
                        100.0, null, 0.0, "Opening", null, null, null,
                        LocalDate.of(2020, 1, 1), AcquisitionDateBound.EXACT, AcquisitionMode.PURCHASE,
                        OpeningSource.HAND, false, null));
                entityManager.flush();
                Integer writerPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                buy.set(executor.submit(this::buyBeforeOpening));
                await().atMost(Duration.ofSeconds(15)).until(() -> Boolean.TRUE.equals(waitingOnKeyLock(writerPid)));
            });
            buy.get().get(15, TimeUnit.SECONDS).expectStatus().isEqualTo(400).expectBody().jsonPath("$.detail")
                    .value(String.class, found -> assertThat(found).contains("opening on 2025-12-10"));
        }
        assertThat(jdbc.queryForObject(
                "SELECT SUM(quantity) FROM portfolio.assets WHERE email = ? AND stock_code = 'INFY'", Double.class, EMAIL))
                .isEqualTo(10.0);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM portfolio.transactions WHERE email = ? AND stock_code = 'INFY'", Integer.class, EMAIL))
                .isEqualTo(0);
    }

    private ResponseSpec buyBeforeOpening() {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", holder);
        body.put("transactionType", "BUY");
        body.put("price", 100.0);
        body.put("quantity", 10.0);
        body.put("transactionDate", "2025-12-09");
        return client.post().uri("/api/v1/me/portfolio/transaction/v2")
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange();
    }

    private Boolean waitingOnKeyLock(Integer writerPid) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM pg_locks
                    WHERE NOT granted AND locktype = 'advisory' AND ? = ANY(pg_blocking_pids(pid)))
                """, Boolean.class, writerPid);
    }
}
