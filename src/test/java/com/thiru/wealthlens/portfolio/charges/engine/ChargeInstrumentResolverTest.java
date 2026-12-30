package com.thiru.wealthlens.portfolio.charges.engine;

import static com.thiru.wealthlens.portfolio.charges.engine.ChargeFixtures.STOCK_CODE;
import static com.thiru.wealthlens.portfolio.charges.engine.ChargeFixtures.TRADE_DATE;
import static com.thiru.wealthlens.portfolio.charges.engine.ChargeFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardClash;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasesRegistered;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The instrument's own charges and attributes, as they stood on the trade date.
 *
 * <p>Simpler than the schedule resolver because there is nothing to rank: a profile is found by the
 * stock code, or by an ISIN the registry names for it (W-452), and the only question is which version was in force. Overlapping versions are a data
 * error, and the later one is the one that was published second.
 */
@ExtendWith(MockitoExtension.class)
class ChargeInstrumentResolverTest {

    @Mock
    private ChargeInstrumentRepository chargeInstrumentRepository;

    @Mock
    private InstrumentAliasService instrumentAliasService;

    @Mock
    private Clock clock;

    @InjectMocks
    private ChargeInstrumentResolver resolver;

    private Instant now = Instant.parse("2026-12-22T10:00:00Z");

    @BeforeEach
    void readTheTestsOwnTime() {
        lenient().when(clock.instant()).thenAnswer(_ -> now);
    }

    @Test
    void resolve_findsTheProfileInForce() {
        // Given
        givenProfiles(profile("prof-1", TRADE_DATE));

        // When / Then
        assertThat(resolver.resolve(trade())).get()
                .extracting(ChargeInstrumentEntity::getId).isEqualTo("prof-1");
    }

    @Test
    void resolve_whenNoProfileIsOnFile_isEmpty() {
        // Given — an equity, or a fund whose reference data has not been loaded
        givenProfiles();

        // When / Then — empty rather than fatal. Blocking a quarterly upload because reference data
        // is missing is the wrong trade; the gap is recorded by the engine instead.
        assertThat(resolver.resolve(trade())).isEmpty();
    }

    @Test
    void resolve_whenVersionsOverlap_prefersTheOneThatStartedLater() {
        // Given — an asset management company revised the exit load without closing the old window
        givenProfiles(profile("old", LocalDate.of(2024, 1, 1)), profile("new", LocalDate.of(2025, 1, 1)));

        // When / Then
        assertThat(resolver.resolve(trade())).get()
                .extracting(ChargeInstrumentEntity::getId).isEqualTo("new");
    }

    @Test
    void resolve_whenTwoVersionsShareAStartDate_isRejectedNamingBoth() {
        // Given — indistinguishable, so choosing either would be arbitrary
        givenProfiles(profile("first", TRADE_DATE), profile("second", TRADE_DATE));

        // When / Then
        assertThatThrownBy(() -> resolver.resolve(trade()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("first")
                .hasMessageContaining("second");
        assertThat(RefusalFacts.of(() -> resolver.resolve(trade()))).isEqualTo(new RateCardRefusal(RateCardRefusal.Reason.DAYS_OVERLAP, Optional.of(STOCK_CODE), List.of(),
                List.of(new RateCardClash("first", "second"))));
    }

    @Test
    void resolve_whenTheTradeNamesNoInstrument_isEmptyWithoutQuerying() {
        // Given — an account-level event such as an annual maintenance charge has no scrip
        // When / Then
        assertThat(resolver.resolve(tradeWithoutStockCode())).isEmpty();
        verify(chargeInstrumentRepository, times(0)).findCandidates(anyString(), any());
    }

    @Test
    void resolve_cachesTheAnswer() {
        // Given
        givenProfiles(profile("prof-1", TRADE_DATE));

        // When
        resolver.resolve(trade());
        resolver.resolve(trade());

        // Then
        verify(chargeInstrumentRepository, times(1)).findCandidates(anyString(), any());
    }

    @Test
    void resolve_whenAnAnswerIsFiveMinutesOld_queriesAgain() {
        // Given — W-307: an answer cached while a card change was still uncommitted must not outlive a few minutes
        givenProfiles(profile("prof-1", TRADE_DATE));
        resolver.resolve(trade());

        // When / Then — a second short of the limit it is still held
        now = now.plus(Duration.ofMinutes(5)).minusSeconds(1);
        resolver.resolve(trade());
        verify(chargeInstrumentRepository, times(1)).findCandidates(anyString(), any());

        now = now.plusSeconds(1);
        resolver.resolve(trade());
        verify(chargeInstrumentRepository, times(2)).findCandidates(anyString(), any());
    }

    @Test
    void evictAll_makesTheNextResolutionQueryAgain() {
        givenProfiles(profile("prof-1", TRADE_DATE));
        resolver.resolve(trade());

        resolver.evictAll();
        resolver.resolve(trade());

        verify(chargeInstrumentRepository, times(2)).findCandidates(anyString(), any());
    }

    @Test
    void resolve_whenAProfileCarriesTheInstrumentsIsin_takesItOverOneSharingTheCode() {
        // Given — the person's own code is also another scheme's shipped code; the registry names the ISIN (W-452, W-650f)
        lenient().when(chargeInstrumentRepository.findCandidates(STOCK_CODE, TRADE_DATE)).thenReturn(List.of(profile("another", TRADE_DATE)));
        when(instrumentAliasService.isinOn(STOCK_CODE, TRADE_DATE)).thenReturn(Optional.of("INF000A01AB1"));
        when(chargeInstrumentRepository.findCandidatesByIsin(List.of("INF000A01AB1"), TRADE_DATE))
                .thenReturn(List.of(profileWithIsin("shipped", "INF000A01AB1")));

        // When / Then
        assertThat(resolver.resolve(trade())).get().extracting(ChargeInstrumentEntity::getId).isEqualTo("shipped");
    }

    @Test
    void resolve_whenNoProfileCarriesTheIsin_takesTheOneCarryingTheCode() {
        // Given — a profile entered by hand without an ISIN
        givenProfiles(profile("by-code", TRADE_DATE));
        when(instrumentAliasService.isinOn(STOCK_CODE, TRADE_DATE)).thenReturn(Optional.of("INF000A01AB1"));

        // When / Then
        assertThat(resolver.resolve(trade())).get().extracting(ChargeInstrumentEntity::getId).isEqualTo("by-code");
    }

    @Test
    void resolve_whenTheCodeHasNoIsinOnTheTradeDate_isEmptyWithoutAskingByIsin() {
        // Given — none registered, or none whose days hold the trade date (W-521)
        givenProfiles();
        when(instrumentAliasService.isinOn(STOCK_CODE, TRADE_DATE)).thenReturn(Optional.empty());

        // When / Then
        assertThat(resolver.resolve(trade())).isEmpty();
        verify(chargeInstrumentRepository, times(0)).findCandidatesByIsin(any(), any());
    }

    @Test
    void resolve_whenTheRegistryRefusesTwoIsinsInForce_passesTheRefusalOn() {
        // Given — a code whose two ISINs the owner has not yet dated (runbook §1.38): pricing either would be a guess
        when(instrumentAliasService.isinOn(STOCK_CODE, TRADE_DATE))
                .thenThrow(new BadRequestException("ISINs INF000A01AB1, INF000B01AB2 are each " + STOCK_CODE + "'s"));

        // When / Then
        assertThatThrownBy(() -> resolver.resolve(trade())).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("INF000A01AB1, INF000B01AB2");
        verify(chargeInstrumentRepository, times(0)).findCandidatesByIsin(any(), any());
    }

    @Test
    void onAliasesRegistered_makesTheNextResolutionQueryAgain() {
        // Given
        givenProfiles(profile("prof-1", TRADE_DATE));
        resolver.resolve(trade());

        // When
        resolver.onAliasesRegistered(new InstrumentAliasesRegistered());
        resolver.resolve(trade());

        // Then
        verify(chargeInstrumentRepository, times(2)).findCandidates(anyString(), any());
    }

    private static ChargeInstrumentEntity profileWithIsin(String id, String isin) {
        ChargeInstrumentEntity instrument = profile(id, TRADE_DATE);
        instrument.setStockCode("SHIPPED_CODE");
        instrument.setIsin(isin);
        return instrument;
    }

    private void givenProfiles(ChargeInstrumentEntity... profiles) {
        when(chargeInstrumentRepository.findCandidates(STOCK_CODE, TRADE_DATE)).thenReturn(List.of(profiles));
    }

    private static ChargeContext tradeWithoutStockCode() {
        ChargeContext base = trade();
        return new ChargeContext(
                base.email(), base.transactionId(), base.orderId(), null, base.accountHolderId(),
                base.brokerName(), base.assetType(), base.segment(), base.exchange(), base.planCode(),
                base.event(), base.transactionDate(), base.corporateActionType(), base.quantity(),
                base.price(), base.lotSize(), base.baseAmounts(), base.lots(), base.attributes());
    }

    private static ChargeInstrumentEntity profile(String id, LocalDate startDate) {
        ChargeInstrumentEntity instrument = new ChargeInstrumentEntity();
        instrument.setId(id);
        instrument.setStockCode(STOCK_CODE);
        instrument.setStartDate(startDate);
        return instrument;
    }
}
