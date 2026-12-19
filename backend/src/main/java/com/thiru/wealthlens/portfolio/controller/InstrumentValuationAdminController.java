package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.service.InstrumentValuationService.Registration;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Accepts dated instrument values that an administrator has verified at source. */
@RequiredArgsConstructor
@AdminApi
@RestController
public class InstrumentValuationAdminController {

    private final InstrumentValuationService instrumentValuationService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/instrument-valuations")
    public Registration register(@Valid @RequestBody ValuationsRequest request) {
        return instrumentValuationService.register(request.valuations());
    }

    public record ValuationsRequest(@NotEmpty List<@NotNull @Valid InstrumentValuation> valuations) {
    }
}
