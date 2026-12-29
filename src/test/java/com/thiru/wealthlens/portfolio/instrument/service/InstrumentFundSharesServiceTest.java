package com.thiru.wealthlens.portfolio.instrument.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.FundSharesRegistration;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.StockFactRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.StockFactRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentFundSharesEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentFundSharesRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InstrumentFundSharesServiceTest {

    private static final String FUND = "PPFAS-FLEXI";
    private static final String YEAR = "2025-2026";

    @Mock
    private InstrumentFundSharesRepository instrumentFundSharesRepository;

    @Mock
    private InstrumentService instrumentService;

    @InjectMocks
    private InstrumentFundSharesService service;

    private static InstrumentFundSharesRequest fund(int listedEquity, int debt) {
        return new InstrumentFundSharesRequest(FUND, YEAR, listedEquity, debt, 0, 0, 0);
    }

    private static InstrumentFundSharesEntity onFile(int listedEquity, int debt) {
        return new InstrumentFundSharesEntity("id-1", FUND, YEAR, listedEquity, debt, 0, 0, 0, null);
    }

    @Test
    void register_whenTheFundIsNotOnFile_writesItAndReportsItCreated() {
        // Given
        when(instrumentFundSharesRepository.findByStockCodeAndTaxYear(FUND, YEAR)).thenReturn(Optional.empty());

        // When
        FundSharesRegistration registration = service.register(List.of(fund(6_800, 500)));

        // Then
        assertThat(registration.created()).containsExactly(FUND + " " + YEAR);
        assertThat(registration.skipped()).isEmpty();
        verify(instrumentFundSharesRepository).saveAll(anyList());
    }

    @Test
    void register_whenTheSameSharesAreOnFile_skipsThem() {
        // Given
        when(instrumentFundSharesRepository.findByStockCodeAndTaxYear(FUND, YEAR)).thenReturn(Optional.of(onFile(6_800, 500)));

        // When
        FundSharesRegistration registration = service.register(List.of(fund(6_800, 500)));

        // Then
        assertThat(registration.created()).isEmpty();
        assertThat(registration.skipped()).containsExactly(FUND + " " + YEAR);
    }

    @Test
    void register_whenOtherSharesAreOnFile_refusesNamingBothAndWritesNothing() {
        // Given
        when(instrumentFundSharesRepository.findByStockCodeAndTaxYear(FUND, YEAR)).thenReturn(Optional.of(onFile(6_800, 500)));

        // When / Then
        assertThatThrownBy(() -> service.register(List.of(fund(6_400, 500))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining(FUND + " " + YEAR + " already holds")
                .hasMessageContaining("nothing was registered");
        verify(instrumentFundSharesRepository, never()).saveAll(anyList());
    }

    @Test
    void register_whenTheYearIsNotWrittenAsTheAppWritesIt_refusesIt() {
        // Given
        InstrumentFundSharesRequest shortYear = new InstrumentFundSharesRequest(FUND, "2025-26", 6_800, 500, 0, 0, 0);

        // When / Then
        assertThatThrownBy(() -> service.register(List.of(shortYear)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("written as 2025-2026, not '2025-26'");
    }

    @Test
    void register_whenAShareIsAboveOneHundredPerCent_refusesNamingTheFund() {
        // When / Then
        assertThatThrownBy(() -> service.register(List.of(fund(10_001, 0))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(FUND + " " + YEAR + ": A fund's share is between 0 and 10000 basis points");
    }

    @Test
    void register_whenAFundAndYearIsListedTwice_refusesTheList() {
        // When / Then
        assertThatThrownBy(() -> service.register(List.of(fund(6_800, 500), fund(6_800, 500))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("is listed twice");
    }

    @Test
    void sharesByYear_whenAFundIsRegistered_answersItsSharesUnderTheirYear() {
        // Given
        when(instrumentFundSharesRepository.findByStockCodeIn(Set.of(FUND, "OTHER"))).thenReturn(List.of(onFile(6_800, 500)));

        // When / Then
        assertThat(service.sharesByYear(Set.of(FUND, "OTHER")))
                .isEqualTo(Map.of(FUND, Map.of(new FinancialYear(2025), new FundShares(6_800, 500, 0, 0, 0))));
    }

    @Test
    void sharesFor_whenRegistered_answersTheFundsShares() {
        // Given
        when(instrumentFundSharesRepository.findByStockCodeAndTaxYear(FUND, YEAR)).thenReturn(Optional.of(onFile(6_800, 500)));

        // When
        Optional<FundShares> shares = service.sharesFor(FUND, new FinancialYear(2025));

        // Then
        assertThat(shares).contains(new FundShares(6_800, 500, 0, 0, 0));
    }

    /** W-881. */
    @Test
    void register_whenRefused_givesTheReasonTheFundAndTheYear() {
        // Given
        when(instrumentFundSharesRepository.findByStockCodeAndTaxYear(FUND, YEAR)).thenReturn(Optional.of(onFile(6_800, 500)));

        // When / Then
        assertThat(facts(fund(6_400, 500))).isEqualTo(of(Reason.ANOTHER_ON_FILE, YEAR));
        assertThat(facts(fund(6_800, 500), fund(6_800, 500))).isEqualTo(of(Reason.LISTED_TWICE, YEAR));
        assertThat(facts(fund(10_001, 0))).isEqualTo(of(Reason.SHARE_OUT_OF_RANGE, YEAR));
        assertThat(facts(new InstrumentFundSharesRequest(FUND, "2025-26", 6_800, 500, 0, 0, 0))).isEqualTo(of(Reason.TAX_YEAR_NOT_READ, "2025-26"));
    }

    private Object facts(InstrumentFundSharesRequest... funds) {
        return RefusalFacts.of(() -> service.register(List.of(funds)));
    }

    private static StockFactRefusal of(Reason reason, String taxYear) {
        return new StockFactRefusal(reason, Optional.of(FUND), Optional.of(taxYear), Optional.empty());
    }
}
