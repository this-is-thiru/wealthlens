package com.thiru.wealthlens.taxplanning.compute;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.taxengine.api.TaxCalculator;
import com.thiru.wealthlens.taxengine.api.TaxLaw;
import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import com.thiru.wealthlens.taxengine.input.LedgerSnapshot;
import com.thiru.wealthlens.taxplanning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.taxplanning.workspace.DraftInputs;
import com.thiru.wealthlens.taxplanning.workspace.DraftService;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraft;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** What one employer's estimate refuses before computing anything (W-454b1, D-1223). */
@ExtendWith(MockitoExtension.class)
class EmployerEstimateServiceTest {

    @Mock
    private DraftService draftService;

    @Mock
    private EngineInputsAssembler assembler;

    @Mock
    private TaxCalculator taxCalculator;

    @Mock
    private TaxLaw taxLaw;

    private EmployerEstimateService service;

    @BeforeEach
    void setUp() {
        // 4-12-2026 in TY 2026-27
        Clock clock = Clock.fixed(Instant.parse("2026-12-04T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        service = new EmployerEstimateService(draftService, assembler, taxCalculator, taxLaw, clock);
        FilingDraft draft = new FilingDraft();
        draft.setTaxYearStart(2026);
        DraftInputs inputs = new DraftInputs(EnteredFacts.none(),
                new DraftInputs.Filing(null, null, List.of(), null, List.of(), Map.of(), null, null), LedgerSnapshot.empty(),
                null, null, null, null);
        when(draftService.ownedDraft("me@example.com", "d-1")).thenReturn(new DraftService.OwnedDraft(draft, inputs));
    }

    @Test
    void estimate_whenTheDayIsAfterTheTaxYear_refuses() {
        // When / Then
        assertThatThrownBy(() -> service.estimate("me@example.com", "d-1", 0, Optional.of(LocalDate.parse("2027-04-01"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("asOf must fall in the draft's tax year, 2026-04-01 to 2027-03-31");
        verifyNoInteractions(taxCalculator);
    }

    @Test
    void estimate_whenTheDraftHasNoSuchEmployment_refuses() {
        // When / Then — today, 4-12-2026, is in the year; the draft has no employment
        assertThatThrownBy(() -> service.estimate("me@example.com", "d-1", 0, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("employment names position 0 but /entered/employments holds 0");
        verifyNoInteractions(taxCalculator);
    }
}
