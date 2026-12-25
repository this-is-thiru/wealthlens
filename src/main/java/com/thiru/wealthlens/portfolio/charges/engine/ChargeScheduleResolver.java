package com.thiru.wealthlens.portfolio.charges.engine;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;

/**
 * Finds the rate card that priced a trade.
 *
 * <h2>A broker's cards are read once, for every day</h2>
 * All a broker's cards are held, superseded ones too, because a transaction backdated into a closed window must still be
 * priced by the card in force then (ADR-12). The day is matched here: asking the database for each day read the same few
 * cards again for every new trade date in an import (W-701).
 *
 * <h2>Specificity, and why a conflict disqualifies</h2>
 * A dimension a card leaves null matches anything; a dimension it declares must agree. A card that
 * disagrees is removed from consideration rather than merely outranked, because outranking is not
 * enough — with no better candidate, an intraday card would go on to price a delivery trade.
 *
 * <p>Among the cards that do agree, the one that says the most wins: a negotiated plan outweighs
 * every published dimension combined, and an exchange outweighs segment and asset type together
 * because NSE and BSE levy different transaction charges. The kind of instrument weighs least: it only
 * parts cards that otherwise say the same, so naming it never outranks another dimension (W-651).
 *
 * <h2>A card must have a rule for the event</h2>
 * A card with no active rule for the trade's event disagrees with it too (D-613, W-304). A maintenance card
 * scopes nothing, since an AMC cycle has no asset type, so on dimensions alone it agrees with every
 * trade; where the trade's own card is missing it would be chosen, price nothing of its own, and the
 * trade would read as priced. Excluded instead, the missing card is reported as missing.
 *
 * <p>Ties on specificity go to the later start date, which is the card published most recently for
 * that scope. A remaining tie is a data error and is refused by name — picking either would be
 * arbitrary, and whichever was picked would quietly price every trade in the window.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class ChargeScheduleResolver {

    private static final int PLAN_CODE_WEIGHT = 16;
    private static final int EXCHANGE_WEIGHT = 8;
    private static final int SEGMENT_WEIGHT = 4;
    private static final int ASSET_TYPE_WEIGHT = 2;
    private static final int INSTRUMENT_KIND_WEIGHT = 1;

    /** The one key the cards naming no broker are held under. */
    private static final String STATUTORY = "STATUTORY";

    private final ChargeScheduleRepository chargeScheduleRepository;
    private final Clock clock;

    /**
     * Rate cards change monthly at most and this runs once per transaction, so the cards are held, a broker with none too.
     * Evicted whenever a card is written, and forgotten after a few minutes in any case ({@link ResolutionCache}).
     */
    private final ResolutionCache<BrokerName, List<ChargeScheduleEntity>> brokerCards = new ResolutionCache<>(this::now);

    /** The cards naming no broker, kept apart so they never answer for a broker's. */
    private final ResolutionCache<String, List<ChargeScheduleEntity>> statutoryCards = new ResolutionCache<>(this::now);

    public Optional<ChargeScheduleEntity> resolve(ChargeContext context) {
        List<ChargeScheduleEntity> eligible = agreeing(brokerCards.get(context.brokerName(),
                broker -> Optional.of(chargeScheduleRepository.findUsableByBroker(broker))), context);

        if (eligible.isEmpty()) {
            log.warn("No charge schedule for broker={} on {} matching assetType={}, segment={}, exchange={},"
                            + " planCode={} with a rule for event={}; transaction {} accrues no charges",
                    context.brokerName(), context.transactionDate(), context.assetType(), context.segment(),
                    context.exchange(), context.planCode(), context.event(), context.transactionId());
            return Optional.empty();
        }
        return Optional.of(mostSpecific(eligible, context, "broker " + context.brokerName()));
    }

    /**
     * The statutory card for this trade: the one naming no broker (D-380, D-381), chosen among
     * statutory cards by the same agreement, specificity and tie rules as a broker's card.
     *
     * <p>Resolved beside the broker's card, never ranked against it: the engine merges the two, so
     * letting them compete would drop one card's charges. Absence is not warned about here: a trade
     * with no statutory card records {@code NO_STATUTORY_SCHEDULE}, which the gaps report lists.
     */
    public Optional<ChargeScheduleEntity> resolveStatutory(ChargeContext context) {
        List<ChargeScheduleEntity> eligible = agreeing(statutoryCards.get(STATUTORY,
                _ -> Optional.of(chargeScheduleRepository.findUsableStatutory())), context);

        return eligible.isEmpty()
                ? Optional.empty()
                : Optional.of(mostSpecific(eligible, context, "the statutory charges"));
    }

    /** Called when a schedule is published or superseded, so the next trade sees the new card. */
    public void evictAll() {
        brokerCards.clear();
        statutoryCards.clear();
    }

    private Instant now() {
        return clock.instant();
    }

    private static List<ChargeScheduleEntity> agreeing(Optional<List<ChargeScheduleEntity>> cards, ChargeContext context) {
        return cards.orElseThrow().stream()
                .filter(card -> isInForce(card, context.transactionDate()))
                .filter(card -> agrees(card, context))
                .toList();
    }

    /** Both ends of a card's window are inside it; a card with no end is still in force. */
    private static boolean isInForce(ChargeScheduleEntity card, LocalDate day) {
        return card.getStartDate() != null && !card.getStartDate().isAfter(day) && (card.getEndDate() == null || !card.getEndDate().isBefore(day));
    }

    private static ChargeScheduleEntity mostSpecific(
            List<ChargeScheduleEntity> eligible, ChargeContext context, String whose) {
        int best = eligible.stream().mapToInt(ChargeScheduleResolver::specificity).max().orElseThrow();
        List<ChargeScheduleEntity> mostSpecific = eligible.stream()
                .filter(candidate -> specificity(candidate) == best)
                .toList();

        return mostRecent(mostSpecific, context, whose);
    }

    private static ChargeScheduleEntity mostRecent(
            List<ChargeScheduleEntity> candidates, ChargeContext context, String whose) {
        if (candidates.size() == 1) {
            return candidates.getFirst();
        }

        LocalDate latest = candidates.stream()
                .map(ChargeScheduleEntity::getStartDate)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);

        List<ChargeScheduleEntity> newest = candidates.stream()
                .filter(candidate -> Objects.equals(candidate.getStartDate(), latest))
                .toList();

        if (newest.size() > 1) {
            String codes = newest.stream()
                    .map(ChargeScheduleEntity::getScheduleCode)
                    .collect(Collectors.joining(", "));
            throw new BadRequestException("More than one charge schedule is equally specific for "
                    + whose + " on " + context.transactionDate() + ": " + codes
                    + ". Close one of their validity windows.");
        }
        return newest.getFirst();
    }

    /** A declared dimension must agree, a null one matches anything, and an active rule must declare the event. */
    private static boolean agrees(ChargeScheduleEntity schedule, ChargeContext context) {
        return matches(schedule.getAssetType(), context.assetType())
                && matches(schedule.getSegment(), context.segment())
                && matches(schedule.getExchange(), context.exchange())
                && matches(schedule.getPlanCode(), context.planCode())
                && matches(schedule.getInstrumentKind(), context.instrumentKind().orElse(null))
                && declaresEvent(schedule, context.event());
    }

    private static boolean declaresEvent(ChargeScheduleEntity schedule, ChargeEvent event) {
        return schedule.getRules() != null
                && schedule.getRules().stream()
                        .anyMatch(rule -> rule.isActive() && rule.getEvents() != null && rule.getEvents().contains(event));
    }

    private static boolean matches(Object declared, Object actual) {
        return declared == null || declared.equals(actual);
    }

    private static int specificity(ChargeScheduleEntity schedule) {
        int score = 0;
        if (schedule.getPlanCode() != null) {
            score += PLAN_CODE_WEIGHT;
        }
        if (schedule.getExchange() != null) {
            score += EXCHANGE_WEIGHT;
        }
        if (schedule.getSegment() != null) {
            score += SEGMENT_WEIGHT;
        }
        if (schedule.getAssetType() != null) {
            score += ASSET_TYPE_WEIGHT;
        }
        if (schedule.getInstrumentKind() != null) {
            score += INSTRUMENT_KIND_WEIGHT;
        }
        return score;
    }
}
