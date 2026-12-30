package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertBreakdown;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayChargesRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayChargesRefusal.UnpricedTrade;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayTradeDay;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.service.IntradayTradesService;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * An intraday trade is priced on the intraday cards and published for tax a day at a time (W-615), and the transactions list shows the day's profit after those charges (W-617), on the shipped cards. Each trade
 * names the delivery segment, as a broker file writes it. Figures by hand in {@code docs/taxplanning-build/plans/W-615.md (tag docs-history-m6)}.
 */
class IntradayChargesIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String YEAR = "2026-2027";
    private static final String DAY = "2026-06-10";

    private static final Map<String, Double> BUY_CHARGES = Map.of("BROKERAGE", 20.0, "EXCHANGE_TXN", 3.07, "IPFT", 0.0,
            "SEBI_FEE", 0.10, "STAMP_DUTY", 3.0, "GST", 4.17);
    private static final Map<String, Double> SALE_CHARGES = Map.of("BROKERAGE", 20.0, "EXCHANGE_TXN", 3.32, "IPFT", 0.0,
            "SEBI_FEE", 0.11, "STT", 27.0, "GST", 4.22);

    @Autowired
    private IntradayTradesService intradayTradesService;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void tradesFor_whenAPairIsSquaredOff_publishesItsValuesAndBothSidesChargesByCode() {
        // Given
        intraday("BUY", 100, 1000, DAY);
        intraday("SELL", 100, 1080, DAY);

        // When
        List<IntradayTradeDay> days = days();

        // Then -- 8,000 less 30.34 and 54.65 is 7,915.01; no lot is made
        assertThat(days).singleElement().satisfies(day -> {
            assertThat(day.stockCode()).isEqualTo("INFY");
            assertThat(day.tradedOn()).isEqualTo(LocalDate.parse(DAY));
            assertThat(day.quantityBought()).isEqualTo(100);
            assertThat(day.quantitySold()).isEqualTo(100);
            assertMoney(100_000, day.purchaseRupees());
            assertMoney(108_000, day.considerationRupees());
            assertBreakdown(BUY_CHARGES, day.acquisition().rupeesByCode());
            assertBreakdown(SALE_CHARGES, day.transfer().rupeesByCode());
        });
        assertThat(portfolioRepository.findByEmail(EMAIL)).isEmpty();
    }

    @Test
    void tradeV2_whenAPairIsIntraday_recordsBothChargesAndFoldsThemIntoTheYear() {
        // When
        intraday("BUY", 100, 1000, DAY);
        intraday("SELL", 100, 1080, DAY);

        // Then -- 30.34 + 54.65 = 84.99 in the rows and in the year's summary, each once
        assertMoney(84.99, userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL).stream()
                .mapToDouble(UserChargeEntity::getTotalCharges).sum());
        assertMoney(84.99, profitAndLossRepository
                .findByEmailAndAccountHolderIdAndFinancialYear(EMAIL, ownHolderId(EMAIL), YEAR).orElseThrow()
                .getRealisedProfits().getYearlyChargeSummary().getTotalCharges());
    }

    @Test
    void tradesFor_whenTheSaleIsVoided_publishesTheDayAsNotSquaredOff() {
        // Given
        intraday("BUY", 100, 1000, DAY);
        intraday("SELL", 100, 1080, DAY);
        TransactionEntity sale = transactionRepository.findByEmail(EMAIL).stream()
                .filter(trade -> trade.getTransactionType() == TransactionType.SELL).findFirst().orElseThrow();
        sale.setVoidedAt(LocalDateTime.of(2026, 6, 11, 0, 0));
        transactionRepository.save(onFile(sale));

        // When / Then -- the buy stands alone, never dropped
        assertThat(days()).singleElement().satisfies(day -> {
            assertThat(day.quantityBought()).isEqualTo(100);
            assertThat(day.quantitySold()).isZero();
            assertMoney(0, day.considerationRupees());
            assertThat(day.transfer().rupeesByCode()).isEmpty();
        });
    }

    @Test
    void tradesFor_whenNoCardPricesATrade_refusesTheYearNamingIt() {
        // Given -- Zerodha's intraday card closed on 1 Jul 2026 with no successor
        assertThat(call(HttpMethod.PATCH, "/api/v1/admin/charges/charge-schedules/ZERODHA_EQ_INTRADAY_2026_03/close?endDate=2026-07-01",
                admin(), null).getStatusCode().value()).isEqualTo(200);
        intraday("BUY", 100, 1000, "2026-08-03");

        // When / Then
        assertThatThrownBy(this::days).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("intraday BUY of INFY on 2026-08-03 at ZERODHA").hasMessageContaining("NO_SCHEDULE");
    }

    @Test
    void tradesFor_whenNoCardPricesSeveralTrades_namesEveryOneOfThem() {
        // Given -- a pair in June that is priced, and one in August, after the card closed on 1 Jul 2026, that is not
        assertThat(call(HttpMethod.PATCH, "/api/v1/admin/charges/charge-schedules/ZERODHA_EQ_INTRADAY_2026_03/close?endDate=2026-07-01",
                admin(), null).getStatusCode().value()).isEqualTo(200);
        intraday("BUY", 100, 1000, DAY);
        intraday("SELL", 100, 1080, DAY);
        intraday("BUY", 100, 1000, "2026-08-03");
        intraday("SELL", 100, 1080, "2026-08-03");
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Infosys Limited' WHERE stock_code = 'INFY'");

        // When
        IntradayChargesRefusal refusal = (IntradayChargesRefusal) RefusalFacts.of(this::days);

        // Then
        assertThat(refusal.reason()).isEqualTo(IntradayChargesRefusal.Reason.CHARGES_NOT_COMPLETE);
        assertThat(refusal.trades()).extracting(UnpricedTrade::stockCode, UnpricedTrade::tradedOn, UnpricedTrade::brokerName, UnpricedTrade::side,
                        UnpricedTrade::stockName)
                .containsExactlyInAnyOrder(tuple("INFY", LocalDate.of(2026, 8, 3), BrokerName.ZERODHA, TransactionType.BUY, "Infosys Limited"),
                        tuple("INFY", LocalDate.of(2026, 8, 3), BrokerName.ZERODHA, TransactionType.SELL, "Infosys Limited"));
        assertThat(refusal.trades()).allSatisfy(trade -> assertThat(transactionRepository.findById(trade.transactionId())).isPresent());
    }

    @Test
    void tradesFor_whenTradesAreDeliveryOrOfAnotherYear_leavesThemOut() {
        // Given -- a delivery buy in the year and an intraday buy on the last day of the year before
        assertThat(tradeV2(trade("INFY", "DELIVERY", "BUY", 10, 1000, DAY)).getStatusCode().value()).isEqualTo(200);
        intraday("BUY", 10, 1000, "2026-03-31");

        // When / Then
        assertThat(days()).isEmpty();
    }

    @Test
    void transactions_whenAPairIsSquaredOff_showTheDaysProfitAfterItsComputedCharges() {
        // Given
        intraday("BUY", 100, 1000, DAY);
        intraday("SELL", 100, 1080, DAY);

        // When / Then -- 1,08,000 - 1,00,000 - 30.34 - 54.65 on both rows
        assertThat(profitsShown()).hasSize(2).allSatisfy(profit -> assertMoney(7915.01, profit.asDouble()));
    }

    @Test
    void transactions_whenNoCardPricesThePair_takeTheEnteredCharges() {
        // Given -- the intraday card closed with no successor, and 50 entered on each side
        assertThat(call(HttpMethod.PATCH, "/api/v1/admin/charges/charge-schedules/ZERODHA_EQ_INTRADAY_2026_03/close?endDate=2026-07-01",
                admin(), null).getStatusCode().value()).isEqualTo(200);
        assertThat(call(HttpMethod.PATCH, "/api/v1/admin/charges/charge-schedules/STATUTORY_EQ_INTRADAY_2025_04/close?endDate=2026-07-01",
                admin(), null).getStatusCode().value()).isEqualTo(200);
        intradayWithEnteredCharge("BUY", 1000);
        intradayWithEnteredCharge("SELL", 1080);

        // When / Then -- 8,000 - 50 - 50
        assertThat(profitsShown()).hasSize(2).allSatisfy(profit -> assertMoney(7900, profit.asDouble()));
    }

    @Test
    void transactions_whenTheDayIsNotSquaredOff_showNoProfit() {
        // Given
        intraday("BUY", 100, 1000, DAY);

        // When / Then
        assertThat(profitsShown()).singleElement().satisfies(profit -> assertThat(profit.isNull()).isTrue());
    }

    private List<JsonNode> profitsShown() {
        List<JsonNode> profits = new ArrayList<>();
        json(get("/api/v1/me/portfolio/transactions")).get("content").forEach(row -> profits.add(row.get("intradayProfit")));
        return profits;
    }

    private void intradayWithEnteredCharge(String side, double price) {
        Map<String, Object> body = trade("INFY", "DELIVERY", side, 100, price, "2026-08-03");
        body.put("tradeNature", TradeNature.INTRADAY.name());
        body.put("brokerCharges", 50);
        assertThat(tradeV2(body).getStatusCode().value()).isEqualTo(200);
    }

    private List<IntradayTradeDay> days() {
        return intradayTradesService.tradesFor(EMAIL, YEAR, new TradeHolder(ownHolderId(EMAIL)));
    }

    private void intraday(String side, double quantity, double price, String date) {
        Map<String, Object> body = trade("INFY", "DELIVERY", side, quantity, price, date);
        body.put("tradeNature", TradeNature.INTRADAY.name());
        assertThat(tradeV2(body).getStatusCode().value()).isEqualTo(200);
    }
}
