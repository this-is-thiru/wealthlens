package com.thiru.wealthlens.tax.engine.api;

import java.util.List;

/**
 * What a year lets a person choose from when they ask how their pay could change, so that a front end keeps no list of its own (W-814).
 * One employment may still refuse a choice, and says why when it is run.
 *
 * @param pay the pay that may move, or fund the moves
 * @param funds the employer's funds that may move
 * @param contributions the employee's own contributions that may rise, paid from take-home
 */
public record PayChoices(List<Choice> pay, List<Choice> funds, List<Choice> contributions) {

    public PayChoices {
        pay = List.copyOf(pay);
        funds = List.copyOf(funds);
        contributions = List.copyOf(contributions);
    }

    /** One choice, by the code a request names it by and the name a user sees. */
    public record Choice(String code, String displayName) {
    }
}
