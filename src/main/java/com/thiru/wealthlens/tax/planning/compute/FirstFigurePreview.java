package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import java.util.List;
import java.util.Optional;

/**
 * What a first figure would show, with no draft and no computation kept (W-757), so neither a draft's id nor a receipt is given: nobody
 * could open it afterwards.
 *
 * @param figures one estimate per regime the year compares, the year's default first
 */
public record FirstFigurePreview(List<Estimate> figures) {

    public FirstFigurePreview {
        figures = List.copyOf(figures);
    }

    /**
     * The year's tax under one regime.
     *
     * @param regime the regime's code
     * @param capitalGainsIncluded whether the portfolio's gains were read: only for the profile that holds it
     * @param band where the bill lies, since a figure from pay alone is coarse
     * @param notIncluded what the figure does not take into account
     */
    public record Estimate(String regime, ComputedTax.Figures figures, boolean capitalGainsIncluded, Optional<Band> band,
            List<String> notIncluded) {

        static Estimate of(DraftComputationView computed) {
            return new Estimate(computed.tax().provenance().regime(), computed.tax().figures(), computed.capitalGainsIncluded(),
                    computed.band(), computed.notIncluded());
        }
    }
}
