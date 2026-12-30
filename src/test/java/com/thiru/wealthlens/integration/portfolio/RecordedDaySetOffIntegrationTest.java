package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/**
 * Setting off a day already recorded as deliveries (W-641), on the shipped cards. Zerodha's intraday charges by hand in
 * {@code docs/taxplanning-build/plans/W-624.md (tag docs-history-m6)}: 30.34 on a buy of 100 at 1,000 and 54.65 on a sale of 100 at 1,080.
 */
class RecordedDaySetOffIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String SET_OFF = "/api/v1/me/portfolio/transactions/same-day-set-offs";
    private static final String DAY = "2026-06-10";

    @Autowired
    private TradeAmendmentRepository tradeAmendmentRepository;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void setOff_whenTheWholeDayIsMatched_makesBothTradesIntradayAtIntradayCharges() {
        // Given
        delivery("BUY", 100, 1000, DAY);
        delivery("SELL", 100, 1080, DAY);

        // When
        JsonNode answer = setOffDay();

        // Then -- 8,000 less 30.34 and 54.65, no lot, no sale row, one log row a trade
        assertThat(answer.get("intradayQuantity").asDouble()).isEqualTo(100);
        assertThat(answer.get("corrections").valueStream().map(row -> row.get("accountHolderName").asString())).hasSize(2).containsOnly("Self");
        assertThat(trades()).hasSize(2).allSatisfy(trade -> assertThat(trade.getTradeNature()).isEqualTo(TradeNature.INTRADAY));
        assertMoney(84.99, profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(EMAIL, ownHolderId(EMAIL),
                FinancialYear.parse("2026-2027").label()).orElseThrow().getRealisedProfits().getYearlyChargeSummary().getTotalCharges());
        assertThat(json(get("/api/v1/me/portfolio/transactions")).get("content").valueStream().map(row -> row.get("intradayProfit")))
                .hasSize(2).allSatisfy(profit -> assertMoney(7_915.01, profit.asDouble()));
        assertThat(heldQuantity()).isZero();
        assertThat(tradeOutcomeRepository.findAll()).isEmpty();
        assertThat(tradeAmendmentRepository.findAll()).hasSize(2)
                .allSatisfy(logged -> assertThat(logged.getKind()).isEqualTo(AmendmentKind.SAME_DAY_SET_OFF));
    }

    @Test
    void setOff_whenPartOfTheBuyIsMatched_splitsItAndASecondRunChangesNothing() {
        // Given
        delivery("BUY", 100, 1000, DAY);
        delivery("SELL", 60, 1080, DAY);
        String boughtId = trades().stream().filter(trade -> trade.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow().getId();

        // When
        setOffDay();

        // Then -- the recorded buy keeps its id and the 40 delivered; 60 of it is a trade of its own
        assertThat(described()).containsExactly("BUY 40.0 delivery", "BUY 60.0 INTRADAY", "SELL 60.0 INTRADAY");
        assertThat(transactionRepository.findById(boughtId).orElseThrow().getQuantity()).isEqualTo(40);
        assertThat(heldQuantity()).isEqualTo(40);
        assertThat(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL)).hasSize(3);

        // When / Then
        assertThat(setOffDay().get("intradayQuantity").asDouble()).isZero();
        assertThat(described()).containsExactly("BUY 40.0 delivery", "BUY 60.0 INTRADAY", "SELL 60.0 INTRADAY");
        assertThat(tradeAmendmentRepository.findAll()).hasSize(2);
    }

    @Test
    void setOff_whenTheFirstSaleBecomesIntraday_movesTheDepositoryChargeToTheSaleStillDelivered() {
        // Given -- the once-a-day depository charge falls on the day's first sale
        delivery("BUY", 100, 900, "2026-05-04");
        delivery("BUY", 50, 1000, DAY);
        delivery("SELL", 50, 1080, DAY);
        delivery("SELL", 30, 1090, DAY);
        assertThat(depositoryChargeOf(50)).isPositive();
        assertThat(depositoryChargeOf(30)).isZero();
        double levied = depositoryChargeOf(50);

        // When
        setOffDay();

        // Then
        assertThat(depositoryChargeOf(50)).isZero();
        assertMoney(levied, depositoryChargeOf(30));
        assertThat(heldQuantity()).isEqualTo(70);
    }

    @Test
    void setOff_whenABuybackIsOpenThatDay_refusesAndChangesNothing() {
        // Given
        delivery("BUY", 100, 1000, DAY);
        delivery("SELL", 100, 1080, DAY);
        CorporateActionEntity buyback = new CorporateActionEntity();
        buyback.setStockCode("INFY");
        buyback.setStockName("INFY");
        buyback.setType(CorporateActionType.BUYBACK);
        buyback.setAssetType(AssetType.EQUITY);
        buyback.setRecordDate(LocalDate.of(2026, 6, 1));
        buyback.setWindowOpens(LocalDate.of(2026, 6, 8));
        buyback.setWindowCloses(LocalDate.of(2026, 6, 12));
        buyback.setWindowSettles(LocalDate.of(2026, 6, 19));
        buyback.setActionPrice("1500");
        buyback.setPriority(1);
        corporateActionRepository.save(buyback);

        // When / Then
        assertRefused(DAY, "INFY on 2026-06-10 not set off: a buyback or open offer was open that day", "BUYBACK_OPEN");
    }

    @Test
    void setOff_whenTheHoldingCannotBeReplayed_refusesAndChangesNothing() {
        // Given -- a trade recorded before the flow was kept
        delivery("BUY", 100, 1000, DAY);
        delivery("SELL", 60, 1080, DAY);
        transactionRepository.saveAll(trades().stream().peek(trade -> trade.setTradeFlow(null)).toList());

        // When / Then
        assertRefused(DAY, "INFY on 2026-06-10 not set off: ", "RECORDED_IN_FIRST_FLOW");
    }

    @Test
    void setOff_whenNoTradeIsOfThatDay_refuses() {
        // Given
        delivery("BUY", 100, 1000, DAY);

        // When / Then
        assertRefused("2026-06-11", "No trade of INFY on 2026-06-11 at ZERODHA on NSE for this holder", "NO_TRADE_THAT_DAY");
    }

    @Test
    void setOff_whenTheDayHoldsAnEntryThatIsNoTrade_refuses() {
        // Given -- the sale of the day came of a company event
        delivery("BUY", 100, 1000, DAY);
        delivery("SELL", 60, 1080, DAY);
        transactionRepository.saveAll(trades().stream().filter(trade -> trade.getTransactionType() == TransactionType.SELL)
                .peek(trade -> trade.setCorporateActionType(CorporateActionType.BUYBACK)).toList());

        // When / Then
        assertRefused(DAY, "this day holds an entry that is not one", "NOT_ONLY_SHARES_TRADED");
    }

    private void delivery(String side, double quantity, double price, String date) {
        ResponseEntity<String> recorded = tradeV2(trade("INFY", "DELIVERY", side, quantity, price, date));
        assertThat(recorded.getStatusCode().value()).as(recorded.getBody()).isEqualTo(200);
    }

    private ResponseEntity<String> setOffOn(String date) {
        Map<String, Object> body = new HashMap<>(Map.of("stockCode", "INFY", "brokerName", "ZERODHA", "accountHolderId",
                ownHolderId(EMAIL), "exchangeName", "NSE", "transactionDate", date, "reason", "W-641 test"));
        return call(HttpMethod.POST, SET_OFF, generateToken(EMAIL), body);
    }

    private JsonNode setOffDay() {
        ResponseEntity<String> answer = setOffOn(DAY);
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        return json(answer);
    }

    private void assertRefused(String date, String detail, String reason) {
        List<String> before = described();
        ResponseEntity<String> answer = setOffOn(date);
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(400);
        assertThat(json(answer).get("detail").asString()).contains(detail);
        assertThat(json(answer).get("refusal").get("reason").asString()).isEqualTo(reason);
        assertThat(described()).isEqualTo(before).noneMatch(trade -> trade.contains("INTRADAY"));
        assertThat(tradeAmendmentRepository.findAll()).isEmpty();
    }

    private List<TransactionEntity> trades() {
        return transactionRepository.findByEmail(EMAIL);
    }

    private List<String> described() {
        return trades().stream().map(trade -> trade.getTransactionType() + " " + trade.getQuantity() + " "
                + (trade.getTradeNature() == TradeNature.INTRADAY ? "INTRADAY" : "delivery")).sorted(Comparator.naturalOrder()).toList();
    }

    private double heldQuantity() {
        return portfolioRepository.findByEmail(EMAIL).stream().mapToDouble(AssetEntity::getQuantity).sum();
    }

    /** The depository charge on the one sale of this quantity. */
    private double depositoryChargeOf(double quantity) {
        String id = trades().stream().filter(trade -> trade.getTransactionType() == TransactionType.SELL && trade.getQuantity() == quantity)
                .findFirst().orElseThrow().getId();
        return userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL).stream()
                .filter(charge -> id.equals(charge.getTransactionId())).findFirst().orElseThrow().getAmountByCode().getOrDefault("DP", 0.0);
    }
}
