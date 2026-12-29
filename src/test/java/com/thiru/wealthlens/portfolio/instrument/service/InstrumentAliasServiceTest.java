package com.thiru.wealthlens.portfolio.instrument.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasesRegistered;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/**
 * The ISIN that was a code's on a day (W-521, D-1298): an ISIN's days are both inclusive, an absent end is open, and two in force on one
 * day are refused rather than one chosen. Days chosen by hand: a change of ISIN with the old one's last day 2024-05-31.
 */
@ExtendWith(MockitoExtension.class)
class InstrumentAliasServiceTest {

    private static final String CODE = "ACME";
    private static final String OLD = "INE000A01011";
    private static final String NEW = "INE000A01029";

    @Mock
    private InstrumentAliasRepository instrumentAliasRepository;

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Spy
    private final ImportFileReads importFileReads = new ImportFileReads(mock(CorporateActionRepository.class));

    @InjectMocks
    private InstrumentAliasService instrumentAliasService;

    @Test
    void isinOn_whenTheIsinChangedOnADay_answersEachOnItsOwnDays() {
        // Given
        givenIsins(isin(OLD, null, LocalDate.of(2024, 5, 31)), isin(NEW, LocalDate.of(2024, 6, 1), null));

        // When / Then — both ends inclusive (C1a)
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 5, 31))).contains(OLD);
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 1))).contains(NEW);
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(1995, 1, 1))).contains(OLD);
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2099, 1, 1))).contains(NEW);
    }

    @Test
    void isinOn_whenTheDayFallsBetweenTwoIsinsDays_isEmpty() {
        // Given
        givenIsins(isin(OLD, null, LocalDate.of(2024, 5, 31)), isin(NEW, LocalDate.of(2024, 6, 10), null));

        // When / Then
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 5))).isEmpty();
    }

    @Test
    void isinOn_whenTheCodeHasNoIsin_isEmpty() {
        // Given
        givenIsins();

        // When / Then
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 1))).isEmpty();
    }

    @Test
    void isinOn_whenTwoIsinsAreOpen_refusesNamingBoth() {
        // Given — registered before W-521, so open at both ends
        givenIsins(isin(NEW, null, null), isin(OLD, null, null));

        // When / Then
        assertThatThrownBy(() -> instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 1)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining(OLD + ", " + NEW).hasMessageContaining("instruments/confirmations");
        assertThat(RefusalFacts.of(() -> instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 1)))).isEqualTo(new InstrumentRefusal(
                InstrumentRefusal.Reason.TWO_ISINS_ON_DAY, CODE, Optional.empty(), Optional.empty(), Optional.empty()));
    }

    @Test
    void stockCodesByIsinOn_whenTheIsinChanged_holdsOnlyTheOneInForceOnTheDay() {
        // Given
        when(instrumentAliasRepository.findByKind(InstrumentAliasKind.ISIN)).thenReturn(List.of(
                isin(OLD, null, LocalDate.of(2024, 5, 31)), isin(NEW, LocalDate.of(2024, 6, 1), null)));

        // When / Then — both ends inclusive, as isinOn
        assertThat(instrumentAliasService.stockCodesByIsinOn(LocalDate.of(2024, 5, 31))).isEqualTo(Map.of(OLD, CODE));
        assertThat(instrumentAliasService.stockCodesByIsinOn(LocalDate.of(2024, 6, 1))).isEqualTo(Map.of(NEW, CODE));
    }

    @Test
    void moveIsin_whenOldIsinIsOpen_closesOldAtPreviousDayAndOpensNewFromEffectiveDate() {
        // Given
        InstrumentAliasEntity oldAlias = isin(OLD, null, null);
        when(instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, NEW)).thenReturn(Optional.empty());
        givenIsins(oldAlias);

        // When
        instrumentAliasService.moveIsin(CODE, NEW, LocalDate.of(2024, 6, 1));

        // Then
        assertThat(oldAlias.getValidTo()).isEqualTo(LocalDate.of(2024, 5, 31));
        ArgumentCaptor<InstrumentAliasEntity> saved = ArgumentCaptor.forClass(InstrumentAliasEntity.class);
        verify(instrumentAliasRepository, Mockito.times(2)).save(saved.capture());
        InstrumentAliasEntity created = saved.getAllValues().get(1);
        assertThat(created.getValue()).isEqualTo(NEW);
        assertThat(created.getStockCode()).isEqualTo(CODE);
        assertThat(created.getValidFrom()).isEqualTo(LocalDate.of(2024, 6, 1));
        assertThat(created.getValidTo()).isNull();
        verify(applicationEventPublisher).publishEvent(any(InstrumentAliasesRegistered.class));
    }

    @Test
    void moveIsin_whenNewIsinAlreadyRegisteredWithSameDays_isIdempotent() {
        // Given
        when(instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, NEW))
                .thenReturn(Optional.of(isin(NEW, LocalDate.of(2024, 6, 1), null)));

        // When
        instrumentAliasService.moveIsin(CODE, NEW, LocalDate.of(2024, 6, 1));

        // Then
        verify(instrumentAliasRepository, never()).save(any());
        verify(applicationEventPublisher, never()).publishEvent(any());
    }

    @Test
    void moveIsin_whenNewIsinBelongsToAnotherCode_refusesWithoutSaving() {
        // Given
        InstrumentAliasEntity other = new InstrumentAliasEntity("id-other", InstrumentAliasKind.ISIN, null, NEW, "OTHER", null, null, null);
        when(instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, NEW)).thenReturn(Optional.of(other));

        // When / Then
        assertThatThrownBy(() -> instrumentAliasService.moveIsin(CODE, NEW, LocalDate.of(2024, 6, 1)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already names OTHER");
        verify(instrumentAliasRepository, never()).save(any());
    }

    @Test
    void moveIsin_whenAFutureIsinOverlapsEffectiveDate_refusesWithoutSaving() {
        // Given
        InstrumentAliasEntity oldAlias = isin(OLD, null, LocalDate.of(2024, 5, 31));
        InstrumentAliasEntity future = isin("INE000A01037", LocalDate.of(2024, 7, 1), null);
        when(instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, NEW)).thenReturn(Optional.empty());
        givenIsins(oldAlias, future);

        // When / Then
        assertThatThrownBy(() -> instrumentAliasService.moveIsin(CODE, NEW, LocalDate.of(2024, 6, 1)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("INE000A01037");
        verify(instrumentAliasRepository, never()).save(any());
    }

    private void givenIsins(InstrumentAliasEntity... isins) {
        when(instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, CODE)).thenReturn(List.of(isins));
    }

    private static InstrumentAliasEntity isin(String value, LocalDate validFrom, LocalDate validTo) {
        return new InstrumentAliasEntity("id-" + value, InstrumentAliasKind.ISIN, null, value, CODE, validFrom, validTo, null);
    }

    /** What each refused entry gives beside its sentence (W-880); OLD is on file for CODE from 1 June 2024, and NEW for OTHER. */
    @Test
    void register_whenAnEntryIsAtFault_givesTheReasonTheStocksAndTheIdentifier() {
        // Given
        LocalDate june = LocalDate.of(2024, 6, 1);
        lenient().when(instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, OLD)).thenReturn(Optional.of(isin(OLD, june, null)));
        lenient().when(instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, NEW))
                .thenReturn(Optional.of(new InstrumentAliasEntity("id-other", InstrumentAliasKind.ISIN, null, NEW, "OTHER", null, null, null)));

        // When / Then
        assertThat(facts(entry(InstrumentAliasKind.ISIN, null, NEW, CODE, null, null))).isEqualTo(of(Reason.NAMES_ANOTHER_STOCK, List.of(CODE, "OTHER"), NEW));
        assertThat(facts(entry(InstrumentAliasKind.ISIN, null, OLD, CODE, null, null))).isEqualTo(of(Reason.DAYS_DIFFER, List.of(CODE), OLD));
        assertThat(facts(entry(InstrumentAliasKind.ISIN, null, "INE1", CODE, null, null))).isEqualTo(of(Reason.NOT_AN_ISIN, List.of(), "INE1"));
        assertThat(facts(entry(InstrumentAliasKind.ISIN, BrokerName.ZERODHA, OLD, CODE, null, null))).isEqualTo(of(Reason.BROKER_NOT_EXPECTED, List.of(), OLD));
        assertThat(facts(entry(InstrumentAliasKind.BROKER_SYMBOL, null, "ACME-EQ", CODE, null, null))).isEqualTo(of(Reason.BROKER_NEEDED, List.of(), "ACME-EQ"));
        assertThat(facts(entry(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.ZERODHA, "ACME-EQ", CODE, june, null)))
                .isEqualTo(of(Reason.DAYS_NOT_EXPECTED, List.of(), "ACME-EQ"));
        assertThat(facts(entry(InstrumentAliasKind.ISIN, null, OLD, CODE, june, june.minusDays(1)))).isEqualTo(of(Reason.DAYS_OUT_OF_ORDER, List.of(), OLD));
        assertThat(facts(entry(InstrumentAliasKind.ISIN, null, " " + OLD, CODE, null, null))).isEqualTo(of(Reason.OUTER_SPACE, List.of(), " " + OLD));
        assertThat(facts(entry(InstrumentAliasKind.ISIN, null, OLD, CODE, null, null), entry(InstrumentAliasKind.ISIN, null, OLD, "OTHER", null, null)))
                .isEqualTo(of(Reason.NAMES_ANOTHER_STOCK, List.of("OTHER", CODE), OLD));
    }

    @Test
    void moveIsin_whenRefused_givesTheReasonTheStocksAndTheIsins() {
        // Given
        LocalDate june = LocalDate.of(2024, 6, 1);
        when(instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, NEW)).thenReturn(Optional.empty());
        givenIsins(isin(OLD, null, null), isin("INE000A01037", null, null));

        // When / Then
        assertThat(RefusalFacts.of(() -> instrumentAliasService.moveIsin(CODE, NEW, june)))
                .isEqualTo(of(Reason.ISINS_SHARE_A_DAY, List.of(CODE), OLD, "INE000A01037"));

        // Given — one ISIN until May, and another from July, which the new one would run into
        givenIsins(isin(OLD, null, june.minusDays(1)), isin("INE000A01037", LocalDate.of(2024, 7, 1), null));

        // When / Then
        assertThat(RefusalFacts.of(() -> instrumentAliasService.moveIsin(CODE, NEW, june)))
                .isEqualTo(of(Reason.ISINS_SHARE_A_DAY, List.of(CODE), NEW, "INE000A01037"));
    }

    private Object facts(InstrumentAliasRequest... entries) {
        return RefusalFacts.of(() -> instrumentAliasService.register(List.of(entries)));
    }

    private static InstrumentAliasRequest entry(InstrumentAliasKind kind, BrokerName broker, String value, String stockCode, LocalDate from, LocalDate to) {
        return new InstrumentAliasRequest(kind, broker, value, stockCode, from, to);
    }

    private static InstrumentEntryRefusal of(Reason reason, List<String> stockCodes, String... identifiers) {
        return new InstrumentEntryRefusal(reason, stockCodes, List.of(identifiers), Optional.empty());
    }
}
