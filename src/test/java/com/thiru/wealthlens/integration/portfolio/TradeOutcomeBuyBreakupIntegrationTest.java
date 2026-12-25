package com.thiru.wealthlens.integration.portfolio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A lot sold in pieces hands the tax side each buy charge by code once in all: every sale takes its share of what is left of
 * a code, as the rupee total already does (W-386a). Expected figures are the buy's own priced breakdown divided by hand.
 */
class TradeOutcomeBuyBreakupIntegrationTest extends AbstractChargeAuditIntegrationTest {

    @Autowired
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Autowired
    private UserChargeService userChargeService;

    /** The code this test trades, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    @Test
    void sellV2_whenALotIsSoldOneShareAtATime_eachCodeSumsToWhatTheBuyPaid() {
        // Given — three shares bought in one V2 buy, priced by the shipped card
        assertEquals(200, tradeV2(trade("INFY", "DELIVERY", "BUY", 3, 1000, "2025-06-02")).getStatusCode().value());
        AssetEntity lot = portfolioRepository.findAll().stream().filter(a -> EMAIL.equals(a.getEmail())).findFirst().orElseThrow();
        Map<String, Double> paid = userChargeService.findOptionalForTransaction(EMAIL, lot.getBuyTransactionIds().getFirst())
                .map(UserChargeEntity::getAmountByCode).orElseThrow();
        assertFalse(paid.isEmpty());

        // When — sold one share at a time
        for (String date : List.of("2025-06-10", "2025-06-11", "2025-06-12")) {
            assertEquals(200, tradeV2(trade("INFY", "DELIVERY", "SELL", 1, 1100, date)).getStatusCode().value());
        }

        // Then — per code: a third of what is left each time (1/3, then 1/2 of the rest, then the rest), summing to what was paid
        List<TradeOutcomeEntity> rows = tradeOutcomeRepository.findByEmail(EMAIL).stream()
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate)).toList();
        assertEquals(3, rows.size());
        paid.forEach((code, amount) -> {
            double first = TMoney.scale(amount / 3);
            double second = TMoney.scale((amount - first) / 2);
            double third = TMoney.scale(amount - first - second);
            MoneyAssert.assertMoney(first, rows.get(0).getBuyChargeBreakup().get(code));
            MoneyAssert.assertMoney(second, rows.get(1).getBuyChargeBreakup().get(code));
            MoneyAssert.assertMoney(third, rows.get(2).getBuyChargeBreakup().get(code));
        });
    }
}
