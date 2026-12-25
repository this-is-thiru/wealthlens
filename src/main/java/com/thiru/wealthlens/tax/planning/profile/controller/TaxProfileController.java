package com.thiru.wealthlens.tax.planning.profile.controller;

import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRequest;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileResponse;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Taxpayer profiles (TS T8's base, D-046 B3). A {@code /me} route: the caller is the token's, and the service refuses a profile that is not theirs ({@code DR 14} O2). */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/profiles")
@RestController
public class TaxProfileController {

    private final TaxProfileService service;

    @PostMapping
    public TaxpayerProfileResponse create(@CallerEmail String email, @Valid @RequestBody TaxpayerProfileRequest request) {
        return TaxpayerProfileResponse.of(service.create(email, request));
    }

    @GetMapping
    public List<TaxpayerProfileResponse> all(@CallerEmail String email) {
        return service.all(email).stream().map(TaxpayerProfileResponse::of).toList();
    }

    @GetMapping("/{profileId}")
    public TaxpayerProfileResponse one(@CallerEmail String email, @PathVariable String profileId) {
        return TaxpayerProfileResponse.of(service.read(email, profileId));
    }

    @PutMapping("/{profileId}")
    public TaxpayerProfileResponse replace(@CallerEmail String email, @PathVariable String profileId,
            @Valid @RequestBody TaxpayerProfileRequest request) {
        return TaxpayerProfileResponse.of(service.replace(email, profileId, request));
    }
}
