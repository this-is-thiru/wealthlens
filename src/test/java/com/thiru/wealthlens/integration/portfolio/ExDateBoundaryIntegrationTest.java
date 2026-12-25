package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * The one ex-date boundary of trade intake (W-540e3, R-6): a split, bonus or demerger is due before a trade when its ex-date is on
 * or before the trade date, whatever the record date's quarter. Split 2:1, BUY 10 on 2024-01-10.
 */
class ExDateBoundaryIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "ex-date@example.com";
    private static final String STOCK = "RELIANCE";
    private static final String NAME = "Reliance Industries";

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins(STOCK);
    }

    @Test
    void trade_whenASaleFallsOnTheExDateBeforeTheRecordDate_appliesTheSplitFirst() {
        // Given — 10 held from 2024-01-10; a 2:1 split with ex-date 2024-02-01, record date 2024-02-02
        trade("BUY", "2024-01-10", 10, 1000);
        seedSplit(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 2, 2));

        // When — a sale of 20 on the ex-date
        ResponseEntity<String> sold = trade("SELL", "2024-02-01", 20, 1100);

        // Then — the split applied first (R-6), and the 20 post-split shares sold out
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        assertTrue(sold.getBody().contains("applied first: STOCK_SPLIT 2024-02-01"), sold.getBody());
        assertThat(assets()).isEmpty();
    }

    @Test
    void trade_whenASaleIsTheDayBeforeTheExDate_leavesTheSplitForLater() {
        // Given — 10 held from 2024-01-10; the same split
        trade("BUY", "2024-01-10", 10, 1000);
        seedSplit(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 2, 2));

        // When — a sale of 5 on 2024-01-31, before the ex-date
        ResponseEntity<String> sold = trade("SELL", "2024-01-31", 5, 1100);

        // Then — nothing applied first, 5 left, and the split has no ledger row
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        assertFalse(sold.getBody().contains("applied first"), sold.getBody());
        assertThat(assets()).extracting(AssetEntity::getQuantity).containsExactly(5.0);
        assertTrue(appliedCorporateActionRepository.findByEmail(EMAIL).isEmpty());
    }

    @Test
    void trade_whenTheExDateIsInAnEarlierQuarterThanTheRecordDate_appliesItFirst() {
        // Given — 10 held; a 2:1 split with ex-date 2024-03-29 and record date 2024-04-01 (an earlier quarter)
        trade("BUY", "2024-01-10", 10, 1000);
        seedSplit(LocalDate.of(2024, 3, 29), LocalDate.of(2024, 4, 1));

        // When — a sale of 20 on the ex-date
        ResponseEntity<String> sold = trade("SELL", "2024-03-29", 20, 1100);

        // Then — the split applied first, the 20 post-split shares sold out
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        assertTrue(sold.getBody().contains("applied first: STOCK_SPLIT 2024-03-29"), sold.getBody());
        assertThat(assets()).isEmpty();
    }

    private ResponseEntity<String> trade(String side, String date, double quantity, double price) {
        AssetRequest request = new AssetRequest();
        request.setEmail(EMAIL);
        request.setStockCode(STOCK);
        request.setStockName(NAME);
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.EQUITY);
        request.setPrice(price);
        request.setQuantity(quantity);
        request.setTransactionType("SELL".equals(side) ? TransactionType.SELL : TransactionType.BUY);
        request.setAccountHolder("Self");
        request.setTransactionDate(LocalDate.parse(date));
        request.setBrokerCharges(0.0);
        request.setMiscCharges(0.0);
        request.setTimezoneId("Asia/Kolkata");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(EMAIL));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchangeSuccessfully(
                URI.create(serverUrl + "/api/v1/me/portfolio/transaction/v2"),
                HttpMethod.POST, new HttpEntity<>(request, headers), String.class);
    }

    private CorporateActionEntity seedSplit(LocalDate exDate, LocalDate recordDate) {
        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode(STOCK);
        ca.setStockName(NAME);
        ca.setType(CorporateActionType.STOCK_SPLIT);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(recordDate);
        ca.setExDate(exDate);
        ca.setRatio("2:1");
        ca.setPriority(1);
        return corporateActionRepository.save(ca);
    }

    private List<AssetEntity> assets() {
        return portfolioRepository.findByEmail(EMAIL).stream().filter(asset -> STOCK.equals(asset.getStockCode())).toList();
    }
}
