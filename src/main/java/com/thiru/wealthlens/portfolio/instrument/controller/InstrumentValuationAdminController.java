package com.thiru.wealthlens.portfolio.instrument.controller;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationSeedService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationSeedService.SeedReport;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService.Registration;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Lists and accepts dated instrument values that an administrator has verified at source, and seeds the shipped 2018-01-31 table. */
@RequiredArgsConstructor
@AdminApi
@RestController
public class InstrumentValuationAdminController {

    private final InstrumentValuationService instrumentValuationService;
    private final InstrumentValuationSeedService instrumentValuationSeedService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/instrument-valuations")
    public PagedModel<InstrumentValuation> valuations(Pageable pageable) {
        return new PagedModel<>(instrumentValuationService.valuations(pageable));
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/instrument-valuations")
    public Registration register(@Valid @RequestBody ValuationsRequest request) {
        return instrumentValuationService.register(request.valuations());
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/instrument-valuations/seed")
    public SeedReport seed() {
        return instrumentValuationSeedService.seed();
    }

    public record ValuationsRequest(@NotEmpty List<@NotNull @Valid InstrumentValuation> valuations) {
    }
}
