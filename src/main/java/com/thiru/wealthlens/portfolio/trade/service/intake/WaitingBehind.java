package com.thiru.wealthlens.portfolio.trade.service.intake;

import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Per-holding-key guard (W-540b3, C3): refuses a by-hand trade when its stock, broker and holder have open held rows, and
 * holds an upload or broker-import row as {@code WAITING_BEHIND} so FIFO order is kept without blocking other stocks.
 */
@Component
@Order(10)
@RequiredArgsConstructor
public class WaitingBehind implements IntakeCheck {

    private static final Set<IntakeRoute> ROUTES = Set.of(IntakeRoute.BY_HAND, IntakeRoute.UPLOAD, IntakeRoute.BROKER_IMPORT,
            IntakeRoute.TRIED);

    private final HeldTradeService heldTradeService;

    @Override
    public boolean guards(IntakeRoute route) {
        return ROUTES.contains(route);
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        AssetRequest request = trade.request();
        if (trade.route() == IntakeRoute.BY_HAND || trade.route() == IntakeRoute.TRIED) {
            heldTradeService.requireNoneOpenFor(trade.userMail(), request.getStockCode(), request.getBrokerName(),
                    request.getAccountHolderId());
            return Optional.empty();
        }
        if (heldTradeService.hasOpenFor(trade.userMail(), request.getStockCode(), request.getBrokerName(),
                request.getAccountHolderId())) {
            HeldTradeSource source = trade.route() == IntakeRoute.BROKER_IMPORT
                    ? HeldTradeSource.BROKER_IMPORT : HeldTradeSource.BY_HAND;
            heldTradeService.holdWaiting(trade.userMail(), request, new HeldTradeService.Origin(source, TradeFlow.V2, trade.fileRow()));
            return Optional.of(new IntakeVerdict.Held(PortfolioService.HELD_FOR_ANSWER_MESSAGE));
        }
        return Optional.empty();
    }
}
