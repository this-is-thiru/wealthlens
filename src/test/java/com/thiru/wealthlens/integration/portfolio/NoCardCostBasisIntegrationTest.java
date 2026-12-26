package com.thiru.wealthlens.integration.portfolio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.net.URI;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/**
 * A V2 buy no rate card prices keeps its entered charge, and selling it refuses the capital-gains summary rather than guess
 * what the charge was (W-223, D-437).
 */
class NoCardCostBasisIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins(AssetType.GOLD_BOND, "SGB-1");
    }

    private static final String EMAIL = "bondholder@example.com";

    @Autowired
    private CapitalGainsSummaryService capitalGainsSummaryService;

    private void post(TransactionType type, double brokerCharges) {
        post(type, brokerCharges, LocalDate.now());
    }

    private void post(TransactionType type, double brokerCharges, LocalDate date) {
        AssetRequest request = new AssetRequest();
        request.setEmail(EMAIL);
        request.setStockCode("SGB-1");
        request.setStockName("A gold bond");
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.GOLD_BOND);
        request.setMaturityDate(LocalDate.now().plusYears(5));
        request.setPrice(5000.0);
        request.setQuantity(10.0);
        request.setTransactionType(type);
        request.setAccountHolder("Self");
        request.setTransactionDate(date);
        request.setBrokerCharges(brokerCharges);
        request.setMiscCharges(0.0);
        request.setTimezoneId("Asia/Kolkata");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(EMAIL));
        headers.setContentType(MediaType.APPLICATION_JSON);
        var response = exchangeSuccessfully(
                URI.create(serverUrl + "/api/v1/me/portfolio/transaction/v2"),
                HttpMethod.POST, new HttpEntity<>(request, headers), String.class);
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void addTransactionV2_whenNoCardPricesTheBuy_keepsTheEnteredCharge() {
        // When
        post(TransactionType.BUY, 240.0);

        // Then
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).stream().findFirst().orElse(null);
        MoneyAssert.assertMoney(240.0, lot.getBrokerCharges());
    }

    @Test
    void summaryFor_whenASoldLotKeptAnEnteredCharge_namesTheSaleInNoBucket() {
        // Given
        post(TransactionType.BUY, 240.0, LocalDate.now().minusDays(1));
        post(TransactionType.SELL, 0.0);
        String year = FinancialYear.containing(LocalDate.now()).label();

        // When
        CapitalGainsSummary summary = capitalGainsSummaryService.summaryFor(EMAIL, year, ownTrades(EMAIL));

        // Then
        assertTrue(summary.buckets().isEmpty());
        assertEquals(1, summary.salesWithoutFacts().size());
        String missing = summary.salesWithoutFacts().getFirst().missing();
        assertTrue(missing.contains("The sale of SGB-1") && missing.contains("₹240.0 on its purchase"), missing);
    }

    @Test
    void summaryFor_whenASaleKeptAnEnteredCharge_namesTheSaleInNoBucket() {
        // Given — nothing entered on the buy, 30 on the sale
        post(TransactionType.BUY, 0.0, LocalDate.now().minusDays(1));
        post(TransactionType.SELL, 30.0);
        TradeOutcomeEntity row = tradeOutcomeRepository.findByEmail(EMAIL).stream().findFirst().orElse(null);
        String year = FinancialYear.containing(LocalDate.now()).label();

        // When / Then
        MoneyAssert.assertMoney(30.0, row.getSellBrokerCharges());
        String missing = capitalGainsSummaryService.summaryFor(EMAIL, year, ownTrades(EMAIL)).salesWithoutFacts().getFirst().missing();
        assertTrue(missing.contains("₹30.0 on its sale"), missing);
    }

    @Test
    void summaryFor_whenNothingWasEnteredOnEitherSide_computes() {
        // Given
        post(TransactionType.BUY, 0.0, LocalDate.now().minusDays(1));
        post(TransactionType.SELL, 0.0);

        // When / Then
        assertEquals(1, capitalGainsSummaryService.summaryFor(EMAIL, FinancialYear.containing(LocalDate.now()).label(), ownTrades(EMAIL))
                .buckets().size());
    }
}
