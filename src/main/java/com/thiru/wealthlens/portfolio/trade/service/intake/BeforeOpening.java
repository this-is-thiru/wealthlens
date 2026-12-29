package com.thiru.wealthlens.portfolio.trade.service.intake;

import com.thiru.wealthlens.portfolio.holding.service.OpeningPositions;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Keeps trades from being counted alongside the opening that already represents them. */
@Component
@Order(6)
@RequiredArgsConstructor
public class BeforeOpening implements IntakeCheck {

    private final OpeningPositions openings;
    private final TradeValidity tradeValidity;
    private final HeldTradeService heldTradeService;
    private final ImportFileReads importFileReads;

    @Override
    public boolean guards(IntakeRoute route) {
        return true;
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        AssetRequest request = trade.request();
        if (request.getStockCode() == null || request.getBrokerName() == null || request.getTransactionDate() == null) {
            return Optional.empty();
        }
        HoldingKey key = new HoldingKey(trade.userMail().getEmail(), request.getStockCode(),
                request.getBrokerName(), request.getAccountHolderId());
        return importFileReads.firstOpening(key, () -> openings.first(key)).filter(opening -> opening.holdsTradeOn(request.getTransactionDate()))
                .map(opening -> stop(trade, opening));
    }

    private IntakeVerdict stop(IncomingTrade trade, OpeningPositions.Checkpoint opening) {
        if (trade.route() != IntakeRoute.BROKER_IMPORT) {
            throw TradeRefusal.beforeOpening(opening.date(), "The " + opening.description() + "; void it, or upload the broker file");
        }
        tradeValidity.validate(trade.userMail(), trade.request());
        heldTradeService.holdBeforeOpening(trade.userMail(), trade.request(), trade.fileRow(),
                opening.description() + "; " + opening.coverageNeeded());
        return new IntakeVerdict.Held(PortfolioService.HELD_FOR_ANSWER_MESSAGE);
    }
}
