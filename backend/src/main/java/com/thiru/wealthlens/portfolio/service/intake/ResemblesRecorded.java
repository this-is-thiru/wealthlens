package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.PortfolioService;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Holds a trade that resembles one already recorded from the other source (hand vs broker import; W-440e1, W-440e2, W-540b3).
 */
@Component
@Order(30)
@RequiredArgsConstructor
public class ResemblesRecorded implements IntakeCheck {

    private static final Set<IntakeRoute> ROUTES = Set.of(IntakeRoute.BY_HAND, IntakeRoute.UPLOAD, IntakeRoute.BROKER_IMPORT);

    private final HeldTradeService heldTradeService;

    @Override
    public boolean guards(IntakeRoute route) {
        return ROUTES.contains(route);
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        AssetRequest request = trade.request();
        if (trade.route() == IntakeRoute.BY_HAND) {
            return heldTradeService.holdIfImported(trade.userMail(), request, TradeFlow.V2).map(IntakeVerdict.Held::new);
        }
        if (trade.route() == IntakeRoute.UPLOAD && heldTradeService.isRecorded(trade.userMail(), request.getIdempotencyKey())) {
            return Optional.empty();
        }
        Optional<TransactionEntity> resembled = trade.route() == IntakeRoute.BROKER_IMPORT
                ? heldTradeService.resembledByHand(trade.userMail(), request)
                : heldTradeService.resembledImport(trade.userMail(), request);
        if (resembled.isEmpty()) {
            return Optional.empty();
        }
        HeldTradeSource source = trade.route() == IntakeRoute.BROKER_IMPORT
                ? HeldTradeSource.BROKER_IMPORT : HeldTradeSource.BY_HAND;
        heldTradeService.holdResembling(trade.userMail(), request,
                new HeldTradeService.Origin(source, TradeFlow.V2, trade.fileRow()), resembled.get());
        return Optional.of(new IntakeVerdict.Held(PortfolioService.HELD_FOR_ANSWER_MESSAGE));
    }
}
