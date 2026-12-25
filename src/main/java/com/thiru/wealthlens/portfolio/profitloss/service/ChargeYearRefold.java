package com.thiru.wealthlens.portfolio.profitloss.service;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Folds a holder's yearly charge summaries again from the charge rows left after a corrected trade changed them (W-624, W-618). */
@Component
@RequiredArgsConstructor
public class ChargeYearRefold {

    private static final List<ChargeEvent> TRADE_CHARGE_EVENTS = List.of(ChargeEvent.BUY, ChargeEvent.SELL);

    private final UserChargeRepository userChargeRepository;
    private final ProfitAndLossService profitAndLossService;

    public void refold(String email, String holderId, Collection<FinancialYear> years) {
        years.forEach(year -> profitAndLossService.recomputeCharges(email, holderId, year.label(),
                userChargeRepository.findByEmailAndAccountHolderIdAndEventInAndTransactionDateBetween(email, holderId,
                        TRADE_CHARGE_EVENTS, year.startsOn(), year.endsOn())));
    }
}
