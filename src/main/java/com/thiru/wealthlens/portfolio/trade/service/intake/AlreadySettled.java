package com.thiru.wealthlens.portfolio.trade.service.intake;

import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Stops a trade whose idempotency key is already recorded, pending, or resolved as {@code SAME_TRADE} / {@code NOT_A_TRADE}
 * before any blocking check runs (W-540b3, W-585). On {@code BY_HAND} a key still {@code PENDING} answers as held, naming its
 * row and resolution route, and a key already answered says so — neither claims the trade was recorded.
 */
@Component
@Order(5)
@RequiredArgsConstructor
public class AlreadySettled implements IntakeCheck {

    private static final Set<IntakeRoute> ROUTES = Set.of(
            IntakeRoute.BY_HAND, IntakeRoute.UPLOAD, IntakeRoute.BROKER_IMPORT);

    private final HeldTradeService heldTradeService;

    @Override
    public boolean guards(IntakeRoute route) {
        return ROUTES.contains(route);
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        String key = trade.request().getIdempotencyKey();
        if (key == null) {
            return Optional.empty();
        }
        if (trade.route() == IntakeRoute.BY_HAND) {
            Optional<PendingTradeEntity> pending = heldTradeService.pendingForKey(trade.userMail(), key);
            if (pending.isPresent()) {
                return Optional.of(new IntakeVerdict.Held(heldAnswer(pending.get())));
            }
            if (heldTradeService.isAnsweredSameTrade(trade.userMail(), key)) {
                return Optional.of(new IntakeVerdict.Held(HeldTradeService.ANSWERED_BEFORE));
            }
        }
        return heldTradeService.isSettled(trade.userMail(), key)
                ? Optional.of(new IntakeVerdict.AlreadySettled()) : Optional.empty();
    }

    private static String heldAnswer(PendingTradeEntity pending) {
        return "Held for your answer, not recorded: " + pending.getReason()
                + "; answer it at POST /api/v1/me/portfolio/pending-trades/" + pending.getId() + "/resolution";
    }
}
