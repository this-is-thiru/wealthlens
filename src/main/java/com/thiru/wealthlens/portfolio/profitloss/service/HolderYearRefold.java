package com.thiru.wealthlens.portfolio.profitloss.service;

import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Folds a holder's years again, gains and charges, from the sales and charges now on file under that holder: after a broker's rows
 * were deleted (W-586g), or another holder's were moved in (W-750).
 */
@Component
@RequiredArgsConstructor
public class HolderYearRefold {

    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final ChargeYearRefold chargeYearRefold;
    private final ProfitAndLossService profitAndLossService;

    public void refold(String email, String holderId, Collection<FinancialYear> years) {
        for (FinancialYear year : years) {
            profitAndLossService.recomputeGains(email, holderId, year.label(),
                    tradeOutcomeRepository.findMarketSales(email, holderId, year.startsOn(), year.endsOn()));
        }
        chargeYearRefold.refold(email, holderId, years);
    }
}
