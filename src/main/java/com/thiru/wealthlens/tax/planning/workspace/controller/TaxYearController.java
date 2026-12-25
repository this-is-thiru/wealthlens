package com.thiru.wealthlens.tax.planning.workspace.controller;

import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxYearChoices;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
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
}
