package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.SaleWithoutFacts;
import com.thiru.wealthlens.portfolio.trade.dto.enums.MissingSaleFact;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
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
        when(taxCalculator.gains(any())).thenReturn(List.of());

        SaleWithoutFacts left = new SaleWithoutFacts(AssetType.MUTUAL_FUND, "FUND", LocalDate.of(2026, 9, 1), 4, "not registered",
                MissingSaleFact.FUND_SHARES_NOT_REGISTERED, Optional.empty(), Optional.empty());
        when(capitalGainsAdapter.salesFor(eq("user@example.com"), any(), eq(year))).thenReturn(new CapitalGainsAdapter.PortfolioSales(
                new CapitalGainsAdapter.PortfolioGains(
                CapitalGainsInput.none(Instant.parse("2026-11-06T06:30:00Z"), "ref"), List.of(left)), List.of()));

        // When
        CapitalGainsView view = service.view("user@example.com", "p1", 2026, Optional.empty());

        // Then
        assertThat(view.salesWithoutFacts()).containsExactly(left);
        assertThat(view.tax()).as("the gains are short of a sale").isNull();
        verify(taxCalculator, never()).gainsTax(any());
        ArgumentCaptor<LocalDate> readOn = ArgumentCaptor.forClass(LocalDate.class);
        verify(assembler).forCapitalGains(eq(profile), eq(year), eq(regime), readOn.capture(), any());
        assertThat(readOn.getValue()).isEqualTo(LocalDate.of(2027, 3, 31));
    }

    @Test
    void view_whenAHeldLotHasNoTerm_givesTheReasonAsACode() {
        // Given
        TaxpayerProfile profile = new TaxpayerProfile();
        profile.setAccountHolderId("own-holder");
        when(taxProfileService.owned("user@example.com", "p1")).thenReturn(profile);
        when(capitalGainsAdapter.salesFor(any(), any(), any())).thenReturn(new CapitalGainsAdapter.PortfolioSales(
                new CapitalGainsAdapter.PortfolioGains(CapitalGainsInput.none(Instant.parse("2026-11-06T06:30:00Z"), "ref"), List.of()), List.of()));
        LocalDate asOf = LocalDate.of(2026, 11, 6);
        when(heldAssetsViewService.lots(any(), any(), any(), eq(asOf))).thenReturn(List.of(
                new HeldAssetsView.Lot("FUND", null, null, 4, LocalDate.of(2025, 6, 1), null, null, null, null, "not registered",
                        HeldLotNoteReason.FUND_SHARES_NOT_REGISTERED, null, null, null, null),
                new HeldAssetsView.Lot("DEBT", "ZERODHA", "Asha", 4, LocalDate.of(2025, 6, 1), "SHORT_TERM", "ROW", null, null, "always short",
                        HeldLotNoteReason.ALWAYS_SHORT_TERM, null, null, "Debt Fund", InstrumentKind.MUTUAL_FUND)));

        // When
        CapitalGainsView view = service.view("user@example.com", "p1", 2026, Optional.of(asOf));

        // Then — a refusal is only why there is no term
        assertThat(view.held()).extracting(CapitalGainsView.HeldLot::refusalReason)
                .containsExactly(HeldLotNoteReason.FUND_SHARES_NOT_REGISTERED, null);
        assertThat(view.held().getLast()).isEqualTo(new CapitalGainsView.HeldLot("DEBT", 4, LocalDate.of(2025, 6, 1), "SHORT_TERM", "ROW", null,
                null, null, null, "ZERODHA", "Asha", "Debt Fund", InstrumentKind.MUTUAL_FUND));
    }

    @Test
    void view_whenTheProfileNamesNoHolder_refusesWithACode() {
        // Given
        when(taxProfileService.owned("user@example.com", "p1")).thenReturn(new TaxpayerProfile());

        // When / Then
        assertThatThrownBy(() -> service.view("user@example.com", "p1", 2026, Optional.empty()))
                .isInstanceOfSatisfying(ExplainedRefusalException.class, refused -> assertThat(refused.getFacts())
                        .isEqualTo(new TradesTakenRefusal(TradesTakenRefusal.Reason.TAKES_NO_TRADES)));
    }
}
