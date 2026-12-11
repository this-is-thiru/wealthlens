package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Refuses a trade of a stock, broker and holder with rows held for the owner's answer: it could take a lot out of FIFO order. */
@Component
@Order(10)
@RequiredArgsConstructor
public class OpenHeldTradeAhead implements IntakeCheck {

    private static final Set<IntakeRoute> ROUTES = Set.of(IntakeRoute.BY_HAND, IntakeRoute.BROKER_IMPORT);

    private final HeldTradeService heldTradeService;

    @Override
    public boolean guards(IntakeRoute route) {
        return ROUTES.contains(route);
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        heldTradeService.requireNoneOpenFor(trade.userMail(), trade.request().getStockCode(), trade.request().getBrokerName(),
                trade.request().getAccountHolderId());
        return Optional.empty();
    }
}
