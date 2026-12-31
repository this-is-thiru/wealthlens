package com.thiru.wealthlens.portfolio.trade.service.intake;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Holds a sale inside a buyback's window for the owner's accepted quantity (W-540f1, T2). A buy never pends here, and an action
 * with no window cannot match.
 */
@Component
@Order(20)
@RequiredArgsConstructor
public class InsideTenderWindow implements IntakeCheck {

    private static final Set<IntakeRoute> ROUTES = Set.of(IntakeRoute.BY_HAND, IntakeRoute.UPLOAD, IntakeRoute.BROKER_IMPORT,
            IntakeRoute.TRIED);

    private final ImportFileReads importFileReads;
    private final HeldTradeService heldTradeService;

    @Override
    public boolean guards(IntakeRoute route) {
        return ROUTES.contains(route);
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        AssetRequest request = trade.request();
        if (request.getTransactionType() != TransactionType.SELL || request.getTransactionDate() == null) {
            return Optional.empty();
        }
        Optional<CorporateActionEntity> tender = importFileReads
                .actions(request.getStockCode(), CorporateActionType.TENDER_ACTIONS).stream()
                .filter(action -> windowCovers(action, request.getTransactionDate()))
                .findFirst();
        if (tender.isEmpty()) {
            return Optional.empty();
        }
        HeldTradeSource source = trade.route() == IntakeRoute.BROKER_IMPORT
                ? HeldTradeSource.BROKER_IMPORT : HeldTradeSource.BY_HAND;
        heldTradeService.holdInsideTenderWindow(trade.userMail(), request,
                new HeldTradeService.Origin(source, TradeFlow.V2, trade.fileRow()), tender.get());
        return Optional.of(new IntakeVerdict.Held(PortfolioService.HELD_FOR_ANSWER_MESSAGE));
    }

    public static boolean windowCovers(CorporateActionEntity action, LocalDate date) {
        return action.getWindowOpens() != null && action.getWindowSettles() != null
                && !date.isBefore(action.getWindowOpens()) && !date.isAfter(action.getWindowSettles());
    }
}
