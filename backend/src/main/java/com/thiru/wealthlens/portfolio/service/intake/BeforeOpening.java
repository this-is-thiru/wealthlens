package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.OpeningPositions;
import com.thiru.wealthlens.portfolio.service.PortfolioService;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.shared.exception.BadRequestException;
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
    private final HoldingKeyLock holdingKeyLock;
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
        holdingKeyLock.holdFor(key);
        return importFileReads.firstOpening(key, () -> openings.first(key)).filter(opening -> request.getTransactionDate().isBefore(opening.date()))
                .map(opening -> stop(trade, opening));
    }

    private IntakeVerdict stop(IncomingTrade trade, OpeningPositions.Checkpoint opening) {
        if (trade.route() != IntakeRoute.BROKER_IMPORT) {
            throw new BadRequestException("The " + opening.description() + "; void it, or upload the broker file");
        }
        tradeValidity.validate(trade.userMail(), trade.request());
        heldTradeService.holdBeforeOpening(trade.userMail(), trade.request(), trade.fileRow(),
                opening.description() + "; " + opening.coverageNeeded());
        return new IntakeVerdict.Held(PortfolioService.HELD_FOR_ANSWER_MESSAGE);
    }
}
