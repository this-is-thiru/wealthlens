package com.thiru.wealthlens.tax.planning.compute.controller;

import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.planning.compute.FamilyYear;
import com.thiru.wealthlens.tax.planning.compute.FamilyYearRequest;
import com.thiru.wealthlens.tax.planning.compute.FamilyYearService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Several people's tax year read together (W-967). */
@MeApi
@RequestMapping("/families")
@RestController
@RequiredArgsConstructor
public class FamilyYearController {

    private final FamilyYearService familyYearService;

    /** Each person's bill, the total, and what each has left unused; nothing is stored. */
    @PostMapping("/year")
    public FamilyYear year(@CallerEmail String email, @Valid @RequestBody FamilyYearRequest request) {
        return familyYearService.year(email, request);
    }
}
