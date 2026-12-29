package com.thiru.wealthlens.portfolio.charges.dto;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * One problem of a rate card, or of a scheme's own charges (W-884).
 *
 * @param chargeCode the rule it is in, by its charge code; empty where it is the card's own
 * @param field the field at fault, as the card names it
 * @param says the problem in words, a part of the refusal's sentence
 */
public record RateCardProblem(Kind kind, Optional<String> chargeCode, String field, String says) {

    /** What is wrong. */
    public enum Kind {
        /** Something the card or the rule needs is not given. */
        MISSING,
        /** Something is given that a card or rule of this sort does not take. */
        NOT_EXPECTED,
        BELOW_NIL,
        /** The card ends before it starts. */
        DATES_OUT_OF_ORDER,
        /** The card's kind of instrument trades as another asset type. */
        KIND_DIFFERS,
        /** Two rules have one code. */
        CODE_TWICE,
        /** The code is not in the charge catalogue. */
        CODE_NOT_KNOWN,
        /** The bands overlap, or leave a value that is in none. */
        BANDS_DO_NOT_FIT,
        /** The free share is not between 0 and 100 per cent. */
        FREE_UNITS_OUT_OF_RANGE,
        /** The charge it is taken on is not on the card. */
        BASE_NOT_ON_THE_CARD,
        /** The charge it is taken on is worked out after it. */
        BASE_WORKED_OUT_LATER,
        /** An expression cannot be read. */
        NOT_READ,
        /** An expression names something no trade carries. */
        NAME_NOT_KNOWN
    }

    public static RateCardProblem ofCard(Kind kind, String field, String says) {
        return new RateCardProblem(kind, Optional.empty(), field, says);
    }

    public static RateCardProblem ofRule(Kind kind, String chargeCode, String field, String says) {
        return new RateCardProblem(kind, Optional.ofNullable(chargeCode), field, "rule " + chargeCode + " " + says);
    }

    /** Every problem in one sentence. */
    public static String joined(List<RateCardProblem> problems) {
        return problems.stream().map(RateCardProblem::says).collect(Collectors.joining("; "));
    }
}
