package com.thiru.wealthlens.portfolio.charges.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** What a rate card may read of the instrument traded (W-651): only what is on file, whoever asks. */
@ExtendWith(MockitoExtension.class)
class InstrumentAttributesTest {

    private static final String CODE = ChargeFixtures.trade().stockCode();

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private InstrumentFundSharesService instrumentFundSharesService;

    @InjectMocks
    private InstrumentAttributes instrumentAttributes;

    @Test
    void describe_whenAnExchangeTradedFundIsTraded_publishesItsKindAndSharesForTheTradesYear() {
        // Given
        when(instrumentService.kindOf(CODE)).thenReturn(Optional.of(InstrumentKind.EXCHANGE_TRADED_FUND));
        when(instrumentFundSharesService.latestSharesFor(CODE, FinancialYear.containing(ChargeFixtures.TRADE_DATE)))
                .thenReturn(Optional.of(new FundShares(9_990, 10, 5, 7, 0)));

        // When
        ChargeContext described = instrumentAttributes.describe(ChargeFixtures.trade());

        // Then
        assertThat(described.instrumentKind()).contains(InstrumentKind.EXCHANGE_TRADED_FUND);
        assertThat(described.attributes()).containsEntry("listedEquityBasisPoints", 9_990)
                .containsEntry("exchangeTradedFundUnitsBasisPoints", 5).containsEntry("exchangeTradedFundEquityBasisPoints", 7);
    }

    @Test
    void describe_whenAShareIsTraded_readsNoFundsShares() {
        // Given
        when(instrumentService.kindOf(CODE)).thenReturn(Optional.of(InstrumentKind.COMPANY_SHARE));

        // When
        ChargeContext described = instrumentAttributes.describe(ChargeFixtures.trade());

        // Then
        assertThat(described.instrumentKind()).contains(InstrumentKind.COMPANY_SHARE);
        verifyNoInteractions(instrumentFundSharesService);
    }

    @Test
    void describe_whenACallerSuppliesTheFacts_dropsThemAndKeepsItsOthers() {
        // Given — a simulated trade naming its own kind and shares; nothing is on file
        ChargeContext claimed = ChargeFixtures.tradeWithAttributes(
                Map.of("instrumentKind", "EXCHANGE_TRADED_FUND", "listedEquityBasisPoints", 9_990, "accountCompletedYears", 2));

        // When
        ChargeContext described = instrumentAttributes.describe(claimed);

        // Then
        assertThat(described.instrumentKind()).isEmpty();
        assertThat(described.attributes()).isEqualTo(Map.of("accountCompletedYears", 2));
    }
}
