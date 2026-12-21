package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.integration.OpeningBackfillIntegrationTest.tradebook;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.Interceptor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * W-604 p2 (D-1478): verifies that {@code BrokerTradebookImport} clears the request's persistence context after each
 * holding group so Hibernate's auto-flush never accumulates earlier groups' {@link TransactionEntity} rows.
 */
class ImportPersistenceContextIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "import-persistence-ctx@example.com";
    private static final String IMPORTS = "/api/v1/me/portfolio/transactions/broker-imports";

    @Autowired
    private BrokerImportStartService starts;

    @Autowired
    private InstrumentAliasService aliases;

    @DynamicPropertySource
    static void registerFlushInterceptor(DynamicPropertyRegistry registry) {
        registry.add("spring.jpa.properties.hibernate.session_factory.interceptor", FlushCounter.class::getName);
    }

    @Test
    void importTrades_whenAFileHoldsThreeHoldings_keepsOnlyOneGroupsTradesInAnyFlush() {
        // Given — 3 stocks × 4 buys = 12 rows, no earlier trade, so 3 groups and no rebuild
        String[] stocks = {"INFY", "TCS", "WIPRO"};
        String[] isins = {"INE009A01021", "INE467B01029", "INE075A01022"};
        List<InstrumentAliasRequest> aliasRequests = new ArrayList<>();
        for (int i = 0; i < stocks.length; i++) {
            aliasRequests.add(new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null, isins[i], stocks[i], null, null));
        }
        aliases.register(aliasRequests);
        String holder = ownHolderId(EMAIL);
        starts.setStart(UserMail.from(EMAIL), new BrokerImportStartRequest(BrokerName.ZERODHA, holder, LocalDate.of(2023, 1, 1)));

        List<String[]> rows = new ArrayList<>();
        LocalDate base = LocalDate.of(2023, 4, 3);
        for (int s = 0; s < stocks.length; s++) {
            for (int t = 0; t < 4; t++) {
                LocalDate date = base.plusDays(t * 7L);
                String id = stocks[s] + "_" + t;
                rows.add(new String[] {stocks[s], isins[s], date.toString(), "NSE", "EQ", "EQ", "buy", "false",
                    "10", String.valueOf(100 + t * 10), id, id, date + "T10:15:30"});
            }
        }
        byte[] file = tradebook(rows.toArray(String[][]::new));
        FlushCounter.reset();

        // When
        given().header("Authorization", "Bearer " + generateToken(EMAIL))
                .multiPart("file", "three-holdings.xlsx", file)
                .queryParam("brokerName", "ZERODHA")
                .queryParam("accountHolderId", holder)
                .post(IMPORTS)
                .then().statusCode(200);

        // Then — each flush saw at most one group's 4 transactions (without clear(), the third group's flush sees 12)
        assertThat(FlushCounter.maxTransactionsInFlush())
                .as("max TransactionEntity instances seen in any single Hibernate flush")
                .isGreaterThanOrEqualTo(1)
                .isLessThanOrEqualTo(4);
    }

    /** Test-only Hibernate interceptor counting the largest number of {@link TransactionEntity} instances in one flush. */
    public static class FlushCounter implements Interceptor {

        private static final AtomicInteger MAX_TRANSACTIONS_IN_FLUSH = new AtomicInteger();

        static void reset() {
            MAX_TRANSACTIONS_IN_FLUSH.set(0);
        }

        static int maxTransactionsInFlush() {
            return MAX_TRANSACTIONS_IN_FLUSH.get();
        }

        @Override
        public void preFlush(Iterator<Object> entities) {
            int count = 0;
            while (entities.hasNext()) {
                if (entities.next() instanceof TransactionEntity) {
                    count++;
                }
            }
            MAX_TRANSACTIONS_IN_FLUSH.accumulateAndGet(count, Math::max);
        }
    }
}
