package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Stops a file row whose idempotency key is already recorded, pending, or resolved as {@code SAME_TRADE} / {@code NOT_A_TRADE}
 * before any blocking check runs (W-540b3).
 */
@Component
@Order(5)
@RequiredArgsConstructor
public class AlreadySettled implements IntakeCheck {

    private static final Set<IntakeRoute> ROUTES = Set.of(IntakeRoute.UPLOAD, IntakeRoute.BROKER_IMPORT);

    private final HeldTradeService heldTradeService;

    @Override
    public boolean guards(IntakeRoute route) {
        return ROUTES.contains(route);
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        String key = trade.request().getIdempotencyKey();
        if (trade.route() == IntakeRoute.BROKER_IMPORT) {
            return heldTradeService.isSettled(trade.userMail(), key)
                    ? Optional.of(new IntakeVerdict.AlreadySettled()) : Optional.empty();
        }
        return heldTradeService.isAnsweredSameTrade(trade.userMail(), key)
                ? Optional.of(new IntakeVerdict.AlreadySettled()) : Optional.empty();
    }
}
