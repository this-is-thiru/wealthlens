package com.thiru.wealthlens.integration.portfolio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.portfolio.trade.service.TemporaryTransactionService;
import com.thiru.wealthlens.portfolio.trade.service.TransactionService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class ProfitAndLossIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ProfitAndLossService profitAndLossService;

    @Autowired
    private PortfolioService portfolioService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private TemporaryTransactionService temporaryTransactionService;

    @Test
    void getProfitAndLoss_whenExisting_shouldReturnData() {
        // GIVEN
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        ProfitAndLossEntity pnl = new ProfitAndLossEntity(email, ownHolderId(email), "2023-2024");
        RealisedProfits realisedProfits = RealisedProfits.empty();
        FinancialReport delivery = FinancialReport.empty();
        delivery.setProfit(500.0);
        realisedProfits.setGainsByAssetAndSegment(new EnumMap<>(Map.of(AssetType.EQUITY,
                new EnumMap<>(Map.of(TradeSegment.DELIVERY, delivery)))));
        pnl.setRealisedProfits(realisedProfits);
        profitAndLossRepository.save(pnl);

        // WHEN
        var response = profitAndLossService.getProfitAndLoss(userMail, ownHolderId(email), "2023-2024");

        // THEN
        assertNotNull(response);
        assertEquals(email, response.getEmail());
        assertEquals("2023-2024", response.getFinancialYear());
        assertNotNull(response.getRealisedProfits());
        MoneyAssert.assertMoney(500.0, response.getRealisedProfits().getGainsByAssetAndSegment().get(AssetType.EQUITY)
                .get(TradeSegment.DELIVERY).getProfit());
    }

    @Test
    void getProfitAndLoss_whenMissing_shouldReturnEmptyEntity() {
        // GIVEN
        String email = "nonexistent@example.com";
        UserMail userMail = UserMail.from(email);

        // WHEN
        var response = profitAndLossService.getProfitAndLoss(userMail, ownHolderId(email), "2023-2024");

        // THEN
        assertNotNull(response);
        assertNull(response.getEmail());
        assertNull(response.getFinancialYear());
    }

    @Test
    void deleteProfitAndLoss_whenCalled_shouldDeleteByEmail() {
        // GIVEN
        String email = "todelete@example.com";

        ProfitAndLossEntity pnl = new ProfitAndLossEntity(email, ownHolderId(email), "2023-2024");
        profitAndLossRepository.save(pnl);

        assertNotNull(findPnlByEmail(email));

        UserMail userMail = UserMail.from(email);

        // WHEN
        profitAndLossService.deleteProfitAndLoss(userMail);

        // THEN
        assertNull(findPnlByEmail(email));
    }

    // Helper methods


    private ProfitAndLossEntity findPnlByEmail(String email) {
        return profitAndLossRepository.findAllByEmail(email).stream().findFirst().orElse(null);
    }

}
