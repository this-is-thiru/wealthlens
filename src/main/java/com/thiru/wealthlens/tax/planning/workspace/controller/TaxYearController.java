package com.thiru.wealthlens.tax.planning.workspace.controller;

import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.engine.api.PayChoices;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxYearChoices;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** The tax years a draft can be made for, and what each lets it choose (W-706). */
@RequiredArgsConstructor
@MeApi
@RestController
public class TaxYearController {

    private final TaxLaw taxLaw;

    @GetMapping("/tax-years")
    public List<TaxYearChoices> taxYears() {
        return taxLaw.taxYears();
    }

    /** What the pay change may be asked to move in the year (W-814). */
    @GetMapping("/tax-years/{taxYearStart}/pay-choices")
    public PayChoices payChoices(@PathVariable int taxYearStart) {
        return taxLaw.payChoices(TaxYearId.of(taxYearStart));
    }
}
