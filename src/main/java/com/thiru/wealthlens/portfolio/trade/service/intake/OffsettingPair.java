package com.thiru.wealthlens.portfolio.trade.service.intake;

import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Holds a trade that offsets a pending row of the same holding key on the same day, opposite side, equal quantity and price
 * (W-540f1, T3). The pair joins one group, inside or outside a window. It runs after {@code AlreadySettled} (5), so a re-imported
 * row already recorded is skipped rather than pended, and before {@code WaitingBehind} (10), so a return row joins its pending sale's
 * group instead of waiting behind it.
 */
@Component
@Order(7)
@RequiredArgsConstructor
public class OffsettingPair implements IntakeCheck {

    private static final Set<IntakeRoute> ROUTES = Set.of(IntakeRoute.BY_HAND, IntakeRoute.UPLOAD, IntakeRoute.BROKER_IMPORT,
            IntakeRoute.TRIED);

    private final HeldTradeService heldTradeService;

    @Override
    public boolean guards(IntakeRoute route) {
        return ROUTES.contains(route);
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        if (trade.request().getTradeNature() == TradeNature.INTRADAY) {
            // Nothing was delivered, so a pair squared off at one price is no tender returned (W-616).
            return Optional.empty();
        }
        HeldTradeSource source = trade.route() == IntakeRoute.BROKER_IMPORT
                ? HeldTradeSource.BROKER_IMPORT : HeldTradeSource.BY_HAND;
        HeldTradeService.Origin origin = new HeldTradeService.Origin(source, TradeFlow.V2, trade.fileRow());
        Optional<PendingTradeEntity> offsetting = heldTradeService.offsettingPending(trade.userMail(), trade.request());
        if (offsetting.isPresent()) {
            if (offsetting.get().getReasonCode() == PendingReasonCode.EXCEEDS_HOLDING) {
                return Optional.empty();
            }
            heldTradeService.holdOffsettingPair(trade.userMail(), trade.request(), origin, offsetting.get());
            return Optional.of(new IntakeVerdict.Held(PortfolioService.HELD_FOR_ANSWER_MESSAGE));
        }
        if (heldTradeService.hasRecordedOffsettingTrade(trade.userMail(), trade.request())) {
            heldTradeService.holdOffsettingPair(trade.userMail(), trade.request(), origin);
            return Optional.of(new IntakeVerdict.Held(PortfolioService.HELD_FOR_ANSWER_MESSAGE));
        }
        return Optional.empty();
    }
}
