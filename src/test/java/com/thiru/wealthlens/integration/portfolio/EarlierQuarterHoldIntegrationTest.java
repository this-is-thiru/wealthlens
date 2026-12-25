package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

/**
 * A split, bonus or demerger recorded in an earlier quarter and not yet performed is applied before a trade, when the user
 * holds lots it would reach (W-289, D-587 C1a; applied first instead of holding the trade since W-540d3c). Before W-289, only an
 * action in the trade's own quarter counted, so a sale in the next quarter drew pre-split units: holding 10, a 2:1 split, selling 4 left (10 − 4) × 2 = 12, not 10 × 2 − 4 = 16.
 */
class EarlierQuarterHoldIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    private static final String OWNER = "held-owner@example.com";
    private static final String HELD = "Transaction stored as temporary transaction";

    @Autowired
    private PortfolioRepository portfolioRepository;


    @BeforeEach
    void splitRecordedLastQuarter() {
        // A 2:1 split recorded 20 Mar 2026 (the January quarter), not performed
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("INFY");
        split.setStockName("Infosys");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2026, 3, 20));
        split.setExDate(LocalDate.of(2026, 3, 20));
        split.setRatio("2:1");
        split.setPriority(1);
        corporateActionRepository.save(split);
    }

    @Test
    void addTransactionV2_whenAnEarlierQuartersSplitIsUnperformed_appliesItBeforeTheSale() {
        // Given -- 10 bought 5 Jan 2026, before the split's record date
        post(trade(TransactionType.BUY, 10, 100, LocalDate.of(2026, 1, 5))).expectBody(String.class)
                .value(answer -> assertThat(answer).doesNotContain(HELD));

        // When -- 4 sold 5 Apr 2026, the next quarter
        ResponseSpec sold = post(trade(TransactionType.SELL, 4, 60, LocalDate.of(2026, 4, 5)));

        // Then -- nothing waits (W-540d3c): the split is applied first and the sale draws post-split units, 10 × 2 − 4 = 16
        sold.expectBody(String.class)
                .value(answer -> assertThat(answer).doesNotContain(HELD).contains("applied first: STOCK_SPLIT 2026-03-20"));
        assertThat(portfolioRepository.findByEmail(OWNER)).extracting(AssetEntity::getQuantity).containsExactly(16.0);
        assertThat(pendingTradeRepository.findAll()).isEmpty();
    }

    @Test
    void addTransactionV2_whenNothingHeldIsReachedByTheEarlierSplit_appliesTheSale() {
        // Given -- 10 bought 2 Apr 2026, the next quarter: the split, recorded before it, reaches nothing of this user's
        post(trade(TransactionType.BUY, 10, 100, LocalDate.of(2026, 4, 2))).expectBody(String.class)
                .value(answer -> assertThat(answer).doesNotContain(HELD));

        // When / Then -- the 5 Apr sale is applied: 10 − 4 = 6
        post(trade(TransactionType.SELL, 4, 60, LocalDate.of(2026, 4, 5))).expectBody(String.class)
                .value(answer -> assertThat(answer).doesNotContain(HELD));
        assertThat(portfolioRepository.findByEmail(OWNER)).extracting(AssetEntity::getQuantity).containsExactly(6.0);
    }

    private ResponseSpec post(Map<String, Object> body) {
        return client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(OWNER))
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange().expectStatus().isEqualTo(200);
    }

    private static Map<String, Object> trade(TransactionType type, double quantity, double price, LocalDate date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", BrokerName.ZERODHA.name());
        body.put("assetType", AssetType.EQUITY.name());
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionType", type.name());
        body.put("transactionDate", date.toString());
        return body;
    }
}
