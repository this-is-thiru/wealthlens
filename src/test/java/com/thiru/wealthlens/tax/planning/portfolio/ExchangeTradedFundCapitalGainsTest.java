package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Hand-worked W-650h examples (D-1632): an exchange-traded fund's unit is stored and charged as a share, and taxed as a fund's by its
 * holdings shares for the year of sale. A fund with 99.9% in listed equity is equity-oriented (at least 65%): twelve months, and the listed
 * part with STT on the sale alone. One holding silver is not: its listed unit has twelve months too, and the other or the slab part (W-638).
 */
class ExchangeTradedFundCapitalGainsTest {

    private static final String EMAIL = "etf-holder@example.com";
    private static final String STOCK = "INDEXETF";
    private static final FundShares SHARES_OF_COMPANIES = new FundShares(9_990, 10, 0, 0, 0);
    private static final FundShares SILVER = new FundShares(0, 0, 0, 0, 0);

    @ParameterizedTest(name = "TY {0}: bought {1}, sold {2} → {3}")
    @CsvSource({
        "2025, 2024-05-10, 2025-08-11, LONG_TERM_LISTED_EQUITY",
        "2025, 2025-05-05, 2025-08-11, SHORT_TERM_LISTED_EQUITY",
        "2026, 2024-05-10, 2026-08-10, LONG_TERM_LISTED_EQUITY",
        "2026, 2026-01-05, 2026-08-10, SHORT_TERM_LISTED_EQUITY"
    })
    void compute_whenTheFundHoldsShares_takesTheListedPartWithSttOnTheSaleAlone(int year, LocalDate boughtOn, LocalDate soldOn, String part) {
        // Given — 10 units bought at ₹300 with no STT, sold at ₹350 with it: 3,500 − 3,000 = 500

        // When
        CapitalGainsHead head = compute(year, Optional.of(SHARES_OF_COMPANIES), sale(boughtOn, soldOn, TradeSegment.DELIVERY));

        // Then
        assertThat(head.parts()).containsEntry(new CapitalGainsPart(part), Money.of("500"));
    }

    @ParameterizedTest(name = "TY {0}: bought {1}, sold {2}, STT on the sale {3} → {4}")
    @CsvSource({
        "2025, 2024-05-10, 2025-08-11, 0.0, LONG_TERM_LISTED_EQUITY",
        "2025, 2025-05-05, 2025-08-11, , SHORT_TERM_LISTED_EQUITY",
        "2026, 2024-05-10, 2026-08-10, , LONG_TERM_LISTED_EQUITY",
        "2026, 2026-01-05, 2026-08-10, 0.0, SHORT_TERM_LISTED_EQUITY"
    })
    void compute_whenTheSalesSttIsNilOrHasNoLine_keepsTheListedPart(int year, LocalDate boughtOn, LocalDate soldOn, Double stt, String part) {
        // Given — W-651: 0.001% of 3,500 rounds to nil, or the figures were not on file; a delivery sale at NSE is chargeable all the same
        TradeOutcomeEntity sale = sale(boughtOn, soldOn, TradeSegment.DELIVERY);
        sale.setSellChargeBreakup(stt == null ? Map.of("BROKERAGE", 0.0) : Map.of("BROKERAGE", 0.0, "STT", stt));

        // When
        CapitalGainsHead head = compute(year, Optional.of(SHARES_OF_COMPANIES), sale);

        // Then
        assertThat(head.parts()).containsEntry(new CapitalGainsPart(part), Money.of("500"));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compute_whenTheUnitCameFromAMergerOfUnstatedRoute_keepsTheListedPart(int year) {
        // Given — W-653: how the old unit was bought is asked of a share alone, so a fund's unit loses nothing by not saying
        TradeOutcomeEntity sale = sale(LocalDate.of(2024, 5, 10), LocalDate.of(year, 8, 11), TradeSegment.DELIVERY);
        sale.setAcquisitionMode(AcquisitionMode.CORPORATE_ACTION);
        sale.setAcquisitionCorporateAction(CorporateActionType.MERGER);
        sale.setPreviousOwnerAcquisition(PreviousOwnerAcquisition.UNSTATED);

        // When
        CapitalGainsHead head = compute(year, Optional.of(SHARES_OF_COMPANIES), sale);

        // Then
        assertThat(head.parts()).containsEntry(new CapitalGainsPart("LONG_TERM_LISTED_EQUITY"), Money.of("500"));
    }

    @ParameterizedTest(name = "TY {0}: bought {1}, sold {2} → {3}")
    @CsvSource({
        "2025, 2024-01-10, 2025-08-11, LONG_TERM_OTHER",
        "2025, 2025-05-05, 2025-08-11, SHORT_TERM_SLAB",
        "2026, 2024-01-10, 2026-08-11, LONG_TERM_OTHER",
        "2026, 2026-01-05, 2026-08-10, SHORT_TERM_SLAB"
    })
    void compute_whenTheFundHoldsSilver_takesTwelveMonthsAndNoListedPart(int year, LocalDate boughtOn, LocalDate soldOn, String part) {
        // Given — W-638: 3,500 − 3,000 = 500, on a unit listed on NSE

        // When
        CapitalGainsHead head = compute(year, Optional.of(SILVER), sale(boughtOn, soldOn, TradeSegment.DELIVERY));

        // Then
        assertThat(head.parts()).containsEntry(new CapitalGainsPart(part), Money.of("500"));
    }

    @Test
    void compute_whenTheUnitIsSoldIntraday_isRefusedAsSpeculative() {
        // Given
        LocalDate day = LocalDate.of(2025, 8, 11);

        // When / Then
        assertThatThrownBy(() -> compute(2025, Optional.of(SHARES_OF_COMPANIES), sale(day, day, TradeSegment.INTRADAY)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("CG-SPECULATIVE");
    }

    @Test
    void compute_whenTheYearsSharesAreNotRegistered_isRefusedNamingTheFund() {
        // When / Then
        assertThatThrownBy(() -> compute(2025, Optional.empty(), sale(LocalDate.of(2024, 5, 10), LocalDate.of(2025, 8, 11), TradeSegment.DELIVERY)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The fund INDEXETF was sold in 2025-2026 but its holdings shares for that year are not registered");
    }

    private static TradeOutcomeEntity sale(LocalDate boughtOn, LocalDate soldOn, TradeSegment segment) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId("etf-1");
        row.setEmail(EMAIL);
        row.setStockCode(STOCK);
        row.setAssetType(AssetType.EQUITY);
        row.setBuyDate(boughtOn);
        row.setSellDate(soldOn);
        row.setCorporateActionAdjustedBuyPrice(300.0);
        row.setSellPrice(350.0);
        row.setBuyQuantity(10.0);
        row.setSellQuantity(10.0);
        row.setBuyChargeBreakup(Map.of("BROKERAGE", 0.0));
        row.setSellChargeBreakup(Map.of("STT", 1.0));
        row.setSellExchangeName("NSE");
        row.setSellSegment(segment);
        row.setAccountHolderId(TradeHolders.OWN_ID);
        return row;
    }

    private static CapitalGainsHead compute(int year, Optional<FundShares> fundShares, TradeOutcomeEntity sale) {
        TradeOutcomeRepository rows = mock(TradeOutcomeRepository.class);
        when(rows.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(List.of(sale));
        InstrumentService instruments = mock(InstrumentService.class);
        when(instruments.kindsOf(Set.of(STOCK))).thenReturn(Map.of(STOCK, InstrumentKind.EXCHANGE_TRADED_FUND));
        InstrumentFundSharesService shares = mock(InstrumentFundSharesService.class);
        when(shares.sharesFor(STOCK, new FinancialYear(year))).thenReturn(fundShares);
        CapitalGainsSummaryService summary = new CapitalGainsSummaryService(rows, shares, instruments, Clock.systemUTC(),
                mock(InstrumentValuationService.class), mock(SecurityMovementRepository.class), mock(TransactionRepository.class));
        return (CapitalGainsHead) CapitalGainsHarness.run(year, new CapitalGainsAdapter(summary, mock(HeldTradeService.class), mock(InstrumentService.class), mock(TaxLaw.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year))).value();
    }
}
