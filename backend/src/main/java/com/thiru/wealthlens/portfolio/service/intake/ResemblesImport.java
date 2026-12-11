package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Holds a trade entered by hand that resembles an imported one, for the owner's answer (W-440e2). */
@Component
@Order(30)
@RequiredArgsConstructor
public class ResemblesImport implements IntakeCheck {

    private final HeldTradeService heldTradeService;

    @Override
    public boolean guards(IntakeRoute route) {
        return route == IntakeRoute.BY_HAND;
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        return heldTradeService.holdIfImported(trade.userMail(), trade.request(), TradeFlow.V2).map(IntakeVerdict.Held::new);
    }
}
