package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.service.TemporaryTransactionService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Keeps a trade as a temporary while a split, bonus or demerger before it waits to be performed (W-289). */
@Component
@Order(40)
@RequiredArgsConstructor
public class CorporateActionDue implements IntakeCheck {

    private final TemporaryTransactionService temporaryTransactionService;

    @Override
    public boolean guards(IntakeRoute route) {
        return true;
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        return Optional.ofNullable(temporaryTransactionService.filterOutTransaction(trade.userMail(), trade.request(), TradeFlow.V2))
                .map(IntakeVerdict.AwaitingCorporateAction::new);
    }
}
