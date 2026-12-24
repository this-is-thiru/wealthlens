package com.thiru.wealthlens.taxplanning.compute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.SaleWithoutFacts;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.taxengine.api.ComputedTax;
import com.thiru.wealthlens.taxengine.api.TaxCalculator;
import com.thiru.wealthlens.taxengine.api.TaxLaw;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxplanning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.taxplanning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.taxplanning.profile.TaxProfileService;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfile;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** The capital-gains view reads its year on the year's last day (W-396c), not a date picked inside it. */
@ExtendWith(MockitoExtension.class)
class CapitalGainsViewServiceTest {

    @Mock
    private TaxProfileService taxProfileService;
    @Mock
    private EngineInputsAssembler assembler;
    @Mock
    private CapitalGainsAdapter capitalGainsAdapter;
    @Mock
    private HeldAssetsViewService heldAssetsViewService;
    @Mock
    private TaxCalculator taxCalculator;
    @Mock
    private TaxLaw taxLaw;
    @InjectMocks
    private CapitalGainsViewService service;

    @Test
    void view_whenAYearIsRead_readsItOnTheYearsLastDay() {
        // Given — TY 2026-27 ends on 31-3-2027
        TaxpayerProfile profile = new TaxpayerProfile();
        profile.setAccountHolderId("own-holder");
        TaxYearId year = TaxYearId.of(2026);
        RegimeCode regime = new RegimeCode("NEW_TAX_REGIME");
        when(taxProfileService.owned("user@example.com", "p1")).thenReturn(profile);
        when(taxLaw.defaultRegime(year)).thenReturn(regime);
        ComputedTax computed = mock(ComputedTax.class, RETURNS_DEEP_STUBS);
        when(computed.workings().capitalGainsBuckets()).thenReturn(List.of());
        when(taxCalculator.compute(any())).thenReturn(computed);

        SaleWithoutFacts left = new SaleWithoutFacts(AssetType.MUTUAL_FUND, "FUND", LocalDate.of(2026, 9, 1), 4, "not registered");
        when(capitalGainsAdapter.gainsFor(eq("user@example.com"), any(), eq(year))).thenReturn(new CapitalGainsAdapter.PortfolioGains(
                CapitalGainsInput.none(Instant.parse("2026-11-06T06:30:00Z"), "ref"), List.of(left)));

        // When
        CapitalGainsView view = service.view("user@example.com", "p1", 2026, Optional.empty());

        // Then
        assertThat(view.salesWithoutFacts()).containsExactly(left);
        ArgumentCaptor<LocalDate> readOn = ArgumentCaptor.forClass(LocalDate.class);
        verify(assembler).forCapitalGains(eq(profile), eq(year), eq(regime), readOn.capture(), any());
        assertThat(readOn.getValue()).isEqualTo(LocalDate.of(2027, 3, 31));
    }
}
