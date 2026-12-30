package com.thiru.wealthlens.portfolio.charges.dto;

/**
 * Two rate cards of one scope whose days collide, by their codes, the one that starts first named first (W-884); or two charge profiles
 * of one stock, by their ids (W-904). Where both start on one day, neither comes first.
 */
public record RateCardClash(String earlier, String later) {

    /** As the refusal's sentence names them. */
    public String named() {
        return earlier + " and " + later;
    }
}
