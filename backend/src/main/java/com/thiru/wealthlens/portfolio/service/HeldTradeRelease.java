package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeAnswer;
import com.thiru.wealthlens.portfolio.entity.HeldTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;

/**
 * The owner's answer to a held trade, and the release of the rows waiting behind it (W-440e1, W-440e2; D-1063 C16). Outside
 * {@link PortfolioService}'s transactions, as {@link BrokerTradebookImport} is: each row is a trade of its own, recorded through the
 * flow that received it, and leaves {@code held_trades} in the transaction that records it, so a refusal leaves it held.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class HeldTradeRelease {

    private final HeldTradeService heldTradeService;
    private final TradeCollisionRetry tradeCollisionRetry;
    private final RoundedUnitsSale roundedUnitsSale;

    /**
     * {@code SAME_TRADE} drops the row and keeps its key; {@code DIFFERENT_TRADE} records it. Then the rows waiting behind it are
     * recorded in execution order, until one resembles a trade entered by hand or V2 refuses one: that row is held in its turn.
     */
    public String answer(UserMail userMail, String id, HeldTradeAnswer answer) {
        HeldTradeEntity held = heldTradeService.answerable(userMail, id);
        String answered;
        if (answer == HeldTradeAnswer.SAME_TRADE) {
            heldTradeService.answerSameTrade(id);
            answered = capitalized(HeldTradeService.describe(held)) + " dropped as a trade already recorded";
        } else {
            try {
                record(userMail, held);
            } catch (IllegalArgumentException refused) {
                throw new BadRequestException(capitalized(HeldTradeService.describe(held)) + " not recorded: " + refused.getMessage()
                        + "; it stays held");
            }
            answered = capitalized(HeldTradeService.describe(held)) + " recorded";
        }
        return answered + release(userMail, held);
    }

    private String release(UserMail userMail, HeldTradeEntity answered) {
        int recorded = 0;
        for (HeldTradeEntity waiting : heldTradeService.waitingBehind(answered)) {
            Optional<TransactionEntity> resembled = heldTradeService.resembled(userMail, waiting);
            if (resembled.isPresent()) {
                return "; " + recorded + " waiting rows recorded; " + heldTradeService.holdOnRelease(waiting.getId(), resembled.get());
            }
            try {
                record(userMail, waiting);
            } catch (IllegalArgumentException refused) {
                return "; " + recorded + " waiting rows recorded; " + heldTradeService.holdRefused(waiting.getId(), refused.getMessage());
            }
            recorded++;
        }
        log.info("Held trade answered; {} waiting rows recorded", recorded);
        return "; " + recorded + " waiting rows recorded";
    }

    private void record(UserMail userMail, HeldTradeEntity held) {
        AssetRequest request = HeldTradeService.asRequest(held);
        roundedUnitsSale.sellWhatIsHeldWhenRoundingExplainsTheExcess(userMail, request, held.getUnitDecimals(), held.getFileRow());
        tradeCollisionRetry.recordHeldTrade(userMail, held.getId(), request, held.getTradeFlow());
    }

    private static String capitalized(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
