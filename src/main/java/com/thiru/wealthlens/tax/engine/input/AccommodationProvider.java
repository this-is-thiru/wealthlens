package com.thiru.wealthlens.tax.engine.input;

/** Who provides the accommodation and on what footing — S4 r.15(2) Table I Sl. 1–3; Rules 1962 r.3(1) (D-111). */
public enum AccommodationProvider {

    /** The Central or a State Government, to its own employee — Sl. 1: the licence fee. */
    GOVERNMENT,

    /** Any other employer, owning it — Sl. 2(a): a percentage of salary by the city's population. */
    EMPLOYER_OWNED,

    /** Any other employer, taking it on lease or rent, valued under {@code PERQ-ACCOM-LEASED}. */
    EMPLOYER_LEASED,

    /** A hotel, valued under {@code PERQ-ACCOM-HOTEL}. */
    HOTEL
}
