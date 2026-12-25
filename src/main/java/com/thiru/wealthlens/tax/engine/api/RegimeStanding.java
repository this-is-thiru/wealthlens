package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.election.RegimeOffer;
import com.thiru.wealthlens.tax.engine.rules.regime.BindingSpec;
import java.util.Optional;

/**
 * How one regime stands for the person this year: open, already applying, open by a withdrawal, or barred (W-082e).
 *
 * @param regime the regime's code
 * @param standing how it stands
 * @param says what choosing it commits the person to, or why it is barred; empty where there is nothing to say
 */
public record RegimeStanding(String regime, Kind standing, Optional<String> says) {

    /** How a regime stands. */
    public enum Kind {
        /** It may be chosen, or is the default. */
        OPEN,
        /** An earlier year's choice of it applies with nothing done. */
        CONTINUING,
        /** It may be chosen by withdrawing the regime that continues. */
        BY_WITHDRAWAL,
        /** It may not be chosen; a bill under it is not offered. */
        BARRED
    }

    static RegimeStanding of(RegimeOffer offer) {
        String code = offer.code().value();
        return switch (offer) {
            case RegimeOffer.Available open -> new RegimeStanding(code, Kind.OPEN, committing(open));
            case RegimeOffer.Continuing stays -> new RegimeStanding(code, Kind.CONTINUING, Optional.of(code + " was chosen for "
                    + stays.chosenFor().label() + " with business income, so it applies this year with nothing to do"));
            case RegimeOffer.ByWithdrawal moving -> new RegimeStanding(code, Kind.BY_WITHDRAWAL, Optional.of("Choosing " + code
                    + " withdraws your earlier choice of " + moving.withdrawn().code() + ". "
                    + withdrawals(moving.withdrawn().election().binding())));
            case RegimeOffer.Barred barred -> new RegimeStanding(code, Kind.BARRED, Optional.of(barred.reason()));
        };
    }

    private static Optional<String> committing(RegimeOffer.Available open) {
        if (!open.bindsLaterYears()) {
            return Optional.empty();
        }
        String code = open.code().value();
        String binds = "Choosing " + code + " in a year with business income also applies to later years. "
                + withdrawals(open.regime().election().binding());
        return Optional.of(open.recordedAsChosen() ? binds + ". This app records " + code + " as chosen for this or an earlier year:"
                + " if an earlier year it was chosen for had business income, enter that year in the draft, since the choice may"
                + " already apply" : binds);
    }

    private static String withdrawals(BindingSpec binding) {
        return binding.isUnlimitedWithdrawals() ? "It can be withdrawn in any later year"
                : "Withdrawals allowed in all: " + binding.maxWithdrawals()
                        + "; after that it cannot be chosen again while you have business income";
    }
}
