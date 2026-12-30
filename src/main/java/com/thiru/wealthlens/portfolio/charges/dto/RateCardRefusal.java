package com.thiru.wealthlens.portfolio.charges.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.List;
import java.util.Optional;

/**
 * Why a rate card, or a scheme's own charges, could not be read, published, closed or corrected, or could not price a trade, as
 * facts beside the sentence (W-884, W-904).
 *
 * @param code the card's code, or the scheme's stock code; empty where the shipped cards are checked against each other, or two cards
 *     would price one trade
 * @param problems every problem of an invalid card, else empty
 * @param clashes the cards of one scope whose days collide, when that is the reason, else empty
 */
public record RateCardRefusal(Reason reason, Optional<String> code, List<RateCardProblem> problems, List<RateCardClash> clashes) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        /** The card has problems of its own; each is listed. */
        INVALID,
        ALREADY_ON_FILE,
        NOT_ON_FILE,
        /** No file the app ships has it, so there is nothing to correct it from. */
        NOT_SHIPPED,
        /** It would be closed before the day it starts. */
        ENDS_BEFORE_IT_STARTS,
        /** It starts no later than the open card it would replace. */
        STARTS_BEFORE_THE_OPEN_CARD,
        /** Two cards of one scope would both price a day. */
        DAYS_OVERLAP
    }

    public RateCardRefusal {
        problems = List.copyOf(problems);
        clashes = List.copyOf(clashes);
    }

    public static ExplainedRefusalException of(Reason reason, String code, String message) {
        return new ExplainedRefusalException(message, new RateCardRefusal(reason, Optional.of(code), List.of(), List.of()));
    }

    public static ExplainedRefusalException ofProblems(String code, List<RateCardProblem> problems, String message) {
        return new ExplainedRefusalException(message, new RateCardRefusal(Reason.INVALID, Optional.of(code), problems, List.of()));
    }

    public static ExplainedRefusalException ofClashes(Reason reason, Optional<String> code, List<RateCardClash> clashes, String message) {
        return new ExplainedRefusalException(message, new RateCardRefusal(reason, code, List.of(), clashes));
    }

    /** More than one card, or charge profile, would price a trade: the first of {@code alike} against each other. */
    public static ExplainedRefusalException ofAlike(Optional<String> code, List<String> alike, String message) {
        List<RateCardClash> clashes = alike.stream().skip(1).map(other -> new RateCardClash(alike.getFirst(), other)).toList();
        return ofClashes(Reason.DAYS_OVERLAP, code, clashes, message);
    }
}
