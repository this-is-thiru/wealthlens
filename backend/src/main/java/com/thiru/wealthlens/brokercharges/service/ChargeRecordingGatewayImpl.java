package com.thiru.wealthlens.brokercharges.service;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.dto.context.ChargeContext;
import com.thiru.wealthlens.brokercharges.dto.context.LotSlice;
import com.thiru.wealthlens.brokercharges.dto.enums.AmountBasis;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.service.ChargeRecordingGateway;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * The adapter between the trade path and the engine: it prices a trade, records the computation, and hands it back, so a
 * V2 buy can make it the cost basis (AC-10) and the P&amp;L charge summary can carry it.
 *
 * <p>Two properties are load-bearing and each is asserted rather than assumed:
 *
 * <ul>
 *   <li><b>No asset-type gate.</b> Every asset type reaches the engine (FR-8). The
 *       {@code assetType == EQUITY} gate in {@code ProfitAndLossService} guards the <em>superseded</em>
 *       implementation, which resolves a rate card by broker and date with no asset-type dimension
 *       at all — removing it would price a mutual fund as equity. It stays until Phase C deletes the
 *       path behind it. A non-equity trade with no card of its own is not silently free: it records
 *       a resolution saying so, and the gaps report lists it.
 *   <li><b>A failure is the trade's.</b> Pricing runs inside the trade's transaction, so a failure there marks it
 *       rollback-only and the trade is not recorded whatever is caught here (probed, W-382b, D-1090): the failure is
 *       rethrown naming the trade, never swallowed. A data-access failure passes through as itself, so
 *       {@code TradeCollisionRetry} still sees a lock or a deadlock.
 * </ul>
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class ChargeRecordingGatewayImpl implements ChargeRecordingGateway {

    /** Cash-segment instruments trade in units of one; derivatives do not reach this path yet. */
    private static final int CASH_SEGMENT_LOT_SIZE = 1;

    private final UserChargeService userChargeService;

    @Override
    public Optional<ChargeComputation> record(UserMail userMail, ProfitLossContext profitLossContext) {
        if (userMail == null || profitLossContext == null) {
            return Optional.empty();
        }

        ChargeEvent event = toEvent(profitLossContext.transactionType());
        if (event == null) {
            log.error("Cannot shadow-record transaction {}: unsupported transaction type {}",
                    profitLossContext.transactionId(), profitLossContext.transactionType());
            return Optional.empty();
        }

        try {
            ChargeComputation computation = userChargeService.computeAndRecord(toContext(userMail, profitLossContext, event));
            log.debug("Shadow-recorded {} {} on {}: {} across {} lines, resolution {}",
                    event, profitLossContext.stockCode(), profitLossContext.date(),
                    computation.total(), computation.lines().size(), computation.resolution());
            return Optional.of(computation);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IllegalStateException("Pricing transaction " + profitLossContext.transactionId() + " (" + event + " "
                    + profitLossContext.stockCode() + " on " + profitLossContext.date() + ") failed, so the trade is not recorded", e);
        }
    }

    private static ChargeEvent toEvent(TransactionType transactionType) {
        if (transactionType == null) {
            return null;
        }
        return switch (transactionType) {
            case BUY -> ChargeEvent.BUY;
            case SELL -> ChargeEvent.SELL;
        };
    }

    private static ChargeContext toContext(UserMail userMail, ProfitLossContext context, ChargeEvent event) {
        return new ChargeContext(
                userMail.getEmail(),
                context.transactionId(),
                null,
                context.stockCode(),
                context.accountHolder(),
                context.brokerName(),
                context.assetType(),
                context.segment(),
                context.exchangeName(),
                null,
                event,
                context.date(),
                context.actionType(),
                context.quantity(),
                context.price(),
                CASH_SEGMENT_LOT_SIZE,
                baseAmounts(context),
                lots(context),
                new HashMap<>());
    }

    private static Map<AmountBasis, Double> baseAmounts(ProfitLossContext context) {
        Map<AmountBasis, Double> baseAmounts = new EnumMap<>(AmountBasis.class);
        baseAmounts.put(AmountBasis.TURNOVER, context.price() * context.quantity());
        return baseAmounts;
    }

    /**
     * A disposal consumes lots; a purchase creates one and consumes none.
     *
     * <p>{@code buyContexts} is populated only on the sell path, where {@code PortfolioService}
     * already walks the holdings FIFO. That walk is the same one a holding-period charge needs, so
     * the lots are carried across rather than recomputed — an independently derived second opinion
     * on which lots a sell consumed is a way for the two to disagree.
     */
    private static List<LotSlice> lots(ProfitLossContext context) {
        List<BuyContext> buyContexts = context.buyContexts();
        if (buyContexts == null || buyContexts.isEmpty()) {
            return List.of();
        }
        return buyContexts.stream()
                .map(buy -> new LotSlice(buy.quantity(), buy.date(), buy.price()))
                .toList();
    }
}
