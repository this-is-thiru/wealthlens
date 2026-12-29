package com.thiru.wealthlens.portfolio.instrument.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest.Identifier;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** What a refused confirmation gives beside its sentence (W-880). */
@ExtendWith(MockitoExtension.class)
class InstrumentConfirmationServiceTest {

    @Mock
    private InstrumentRepository instrumentRepository;

    @Mock
    private InstrumentAliasRepository instrumentAliasRepository;

    @Mock
    private InstrumentAliasService instrumentAliasService;

    @Mock
    private Clock clock;

    @InjectMocks
    private InstrumentConfirmationService instrumentConfirmationService;

    @Test
    void confirm_whenAStockIsListedTwice_namesItOnce() {
        // Given
        InstrumentConfirmationRequest acme = share("ACME", null, null);

        // When / Then
        assertThat(facts(acme, share("OTHER", null, null), acme, acme)).isEqualTo(of(Reason.STOCK_LISTED_TWICE, "ACME"));
    }

    @Test
    void confirm_whenWhatIsStatedDoesNotFitTheKind_saysWhich() {
        // When / Then
        assertThat(facts(share("ACME", null, LocalDate.of(2030, 1, 1)))).isEqualTo(of(Reason.BOND_FACTS_NOT_EXPECTED, "ACME"));
        assertThat(facts(share("ACME", Underlying.DEBT, null))).isEqualTo(of(Reason.UNDERLYING_NOT_EXPECTED, "ACME"));
        assertThat(facts(request("FUND", InstrumentKind.MUTUAL_FUND, null, null, isin()))).isEqualTo(of(Reason.UNDERLYING_NEEDED, "FUND"));
        assertThat(facts(request("ACME", InstrumentKind.COMPANY_SHARE, null, null))).isEqualTo(of(Reason.ISIN_NEEDED, "ACME"));
    }

    @Test
    void confirm_whenItsTradesAreOfAnotherType_givesThatType() {
        // Given
        InstrumentEntity onFile = InstrumentEntity.of("ACME");
        onFile.setAssetType(AssetType.EQUITY);
        when(instrumentRepository.findAllById(List.of("ACME"))).thenReturn(List.of(onFile));

        // When / Then
        assertThat(facts(request("ACME", InstrumentKind.MUTUAL_FUND, Underlying.DEBT, null, isin()))).isEqualTo(
                new InstrumentEntryRefusal(Reason.ASSET_TYPE_DIFFERS, List.of("ACME"), List.of(), Optional.of(AssetType.EQUITY)));
    }

    @AfterEach
    void nothingIsWritten() {
        verify(instrumentRepository, never()).saveAllAndFlush(any());
        verify(instrumentAliasService, never()).state(any());
    }

    private Object facts(InstrumentConfirmationRequest... confirmations) {
        return RefusalFacts.of(() -> instrumentConfirmationService.confirm(List.of(confirmations)));
    }

    private static InstrumentEntryRefusal of(Reason reason, String stockCode) {
        return new InstrumentEntryRefusal(reason, List.of(stockCode), List.of(), Optional.empty());
    }

    private static InstrumentConfirmationRequest share(String stockCode, Underlying underlying, LocalDate maturesOn) {
        return request(stockCode, InstrumentKind.COMPANY_SHARE, underlying, maturesOn, isin());
    }

    private static InstrumentConfirmationRequest request(String stockCode, InstrumentKind kind, Underlying underlying, LocalDate maturesOn,
                                                         Identifier... identifiers) {
        return new InstrumentConfirmationRequest(stockCode, stockCode, kind, null, underlying, List.of(identifiers), null, maturesOn);
    }

    private static Identifier isin() {
        return new Identifier(InstrumentAliasKind.ISIN, null, "INE000A01011", null, null);
    }
}
