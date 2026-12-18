package com.thiru.wealthlens.portfolio.service;

import java.time.LocalDate;

/** The quantities at a delivery sale that the available lots cannot cover. */
public record SaleShortfall(LocalDate date, double held, double sold) {

    public String heldReason() {
        return wholeOrDecimal(held) + " held on " + date + ", " + wholeOrDecimal(sold) + " sold";
    }

    static String wholeOrDecimal(double quantity) {
        return quantity == Math.rint(quantity) ? String.valueOf((long) quantity) : String.valueOf(quantity);
    }
}
