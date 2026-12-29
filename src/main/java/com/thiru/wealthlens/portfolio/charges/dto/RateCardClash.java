package com.thiru.wealthlens.portfolio.charges.dto;

/** Two rate cards of one scope whose days collide, by their codes, the one that starts first named first (W-884). */
public record RateCardClash(String earlier, String later) {

    /** As the refusal's sentence names them. */
    public String named() {
        return earlier + " and " + later;
    }
}
