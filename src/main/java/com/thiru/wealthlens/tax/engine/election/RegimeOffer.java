package com.thiru.wealthlens.tax.engine.election;

import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;

/**
 * Whether a regime is open to this assessee for the year, how, and why not where it is not ({@code DR 17} L3; D-222, W-082e).
 *
 * <p>An offer rather than a filtered list: a barred regime with a stated reason is an answer, a missing one is not.
 * {@code DR 17} L3 also has a lapsed offer, for a regime that ends while the assessee is in it (W-146a).
 */
public sealed interface RegimeOffer {

    /** The regime offered or barred. */
    RegimeCode code();

    /**
     * The assessee may compute under the regime.
     *
     * @param regime the regime
     * @param bindsLaterYears whether choosing it this year commits later years
     * @param recordedAsChosen whether the app's own history holds it as chosen by this year while no earlier choice was
     *     entered, so an earlier choice may already bind
     */
    record Available(RegimeSpec regime, boolean bindsLaterYears, boolean recordedAsChosen) implements RegimeOffer {

        public Available {
            requireRegime(regime);
        }

        @Override
        public RegimeCode code() {
            return regime.code();
        }
    }

    /** An earlier year's choice of the regime applies this year with nothing done. */
    record Continuing(RegimeSpec regime, TaxYearId chosenFor) implements RegimeOffer {

        public Continuing {
            requireRegime(regime);
        }

        @Override
        public RegimeCode code() {
            return regime.code();
        }
    }

    /** The regime is open by withdrawing the choice of {@code withdrawn}, which otherwise continues. */
    record ByWithdrawal(RegimeSpec regime, RegimeSpec withdrawn) implements RegimeOffer {

        public ByWithdrawal {
            requireRegime(regime);
            requireRegime(withdrawn);
        }

        @Override
        public RegimeCode code() {
            return regime.code();
        }
    }

    /**
     * The assessee may not.
     *
     * @param code the regime
     * @param reason why, in words a person can act on
     */
    record Barred(RegimeCode code, String reason) implements RegimeOffer {

        public Barred {
            if (code == null || reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("A barred offer needs its regime and the reason");
            }
        }
    }

    private static void requireRegime(RegimeSpec regime) {
        if (regime == null) {
            throw new IllegalArgumentException("An offer needs its regime");
        }
    }
}
