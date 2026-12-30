package com.thiru.wealthlens.portfolio.charges.engine;

import static com.thiru.wealthlens.portfolio.charges.engine.ChargeFixtures.TRADE_DATE;
import static com.thiru.wealthlens.portfolio.charges.engine.ChargeFixtures.rule;
import static com.thiru.wealthlens.portfolio.charges.engine.ChargeFixtures.trade;
import static com.thiru.wealthlens.portfolio.charges.engine.ChargeFixtures.tradeInScope;
import static com.thiru.wealthlens.portfolio.charges.engine.ChargeFixtures.tradeOn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardClash;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.LogCapture;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Which rate card priced a trade.
 *
 * <p>Which cards may price anything — the status predicate — belongs to the repository query and is
 * asserted in {@code ChargeRepositoryIntegrationTest} against a real PostgreSQL. What is under test here
 * is the choice among them: the card of the trade's day, then the one that says the most.
 *
 * <p>A dimension a card leaves null matches anything. A dimension it declares must agree, and a card
 * that disagrees is removed from consideration rather than merely outranked — otherwise an intraday
 * card would price a delivery trade whenever no delivery card existed.
 */
@ExtendWith(MockitoExtension.class)
class ChargeScheduleResolverTest {

    @Mock
    private ChargeScheduleRepository chargeScheduleRepository;

    @Mock
    private Clock clock;

    @InjectMocks
    private ChargeScheduleResolver resolver;

    private Instant now = Instant.parse("2026-12-22T10:00:00Z");

    @BeforeEach
    void readTheTestsOwnTime() {
        lenient().when(clock.instant()).thenAnswer(_ -> now);
    }

    @Test
    void resolve_selectsTheCardWhoseDeclaredDimensionsAllAgree() {
        // Given
        givenCandidates(card("EXACT", AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null, TRADE_DATE));

        // When / Then
        assertThat(resolver.resolve(trade())).get()
                .extracting(ChargeScheduleEntity::getScheduleCode).isEqualTo("EXACT");
    }

    @Test
    void resolve_whenACardDeclaresAConflictingDimension_disqualifiesIt() {
        // Given — an intraday card and nothing else. Outranking is not enough: with no other
        // candidate it would win by default and price a delivery trade at intraday rates.
        givenCandidates(card("INTRADAY", AssetType.EQUITY, TradeSegment.INTRADAY, null, null, TRADE_DATE));

        // When / Then
        assertThat(resolver.resolve(trade())).isEmpty();
    }

    @Test
    void resolve_prefersACardNamingTheAssetTypeOverOneThatMatchesAnything() {
        // Given
        givenCandidates(
                card("GENERIC", null, null, null, null, TRADE_DATE),
                card("EQUITY", AssetType.EQUITY, null, null, null, TRADE_DATE));

        // When / Then
        assertThat(codeOf(resolver.resolve(trade()))).isEqualTo("EQUITY");
    }

    @Test
    void resolve_prefersACardNamingTheSegmentOverOneNamingOnlyTheAssetType() {
        // Given — segment scores 4, asset type 2
        givenCandidates(
                card("EQUITY", AssetType.EQUITY, null, null, null, TRADE_DATE),
                card("DELIVERY", null, TradeSegment.DELIVERY, null, null, TRADE_DATE));

        // When / Then
        assertThat(codeOf(resolver.resolve(trade()))).isEqualTo("DELIVERY");
    }

    @Test
    void resolve_ranksExchangeAboveSegmentAndAssetTypeTogether() {
        // Given — exchange scores 8, which beats segment plus asset type at 6. NSE and BSE levy
        // different transaction charges, so naming the exchange is the more specific statement.
        givenCandidates(
                card("SEGMENT_AND_TYPE", AssetType.EQUITY, TradeSegment.DELIVERY, null, null, TRADE_DATE),
                card("EXCHANGE", null, null, "NSE", null, TRADE_DATE));

        // When / Then
        assertThat(codeOf(resolver.resolve(trade()))).isEqualTo("EXCHANGE");
    }

    @Test
    void resolve_ranksPlanCodeAboveEveryOtherDimensionCombined() {
        // Given — a negotiated rate for one user beats the most specific published card. 16 > 8+4+2+1.
        givenCandidates(
                card("PUBLISHED", AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null, TRADE_DATE),
                card("NEGOTIATED", null, null, null, "PLAN_A", TRADE_DATE));

        // When / Then
        assertThat(codeOf(resolver.resolve(
                tradeInScope(AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", "PLAN_A"))))
                .isEqualTo("NEGOTIATED");
    }

    @Test
    void resolve_whenTwoCardsAreEquallySpecific_prefersTheLaterStartDate() {
        // Given — a repriced card published later for the same scope
        givenCandidates(
                card("APRIL", AssetType.EQUITY, null, null, null, LocalDate.of(2025, 4, 1)),
                card("MAY", AssetType.EQUITY, null, null, null, LocalDate.of(2025, 5, 1)));

        // When / Then
        assertThat(codeOf(resolver.resolve(trade()))).isEqualTo("MAY");
    }

    @Test
    void resolve_whenTwoCardsAreIndistinguishable_isRejectedNamingBoth() {
        // Given — same scope, same start date, both valid. Picking either would be arbitrary, and
        // whichever was picked would price every trade in the window until someone noticed.
        givenCandidates(
                card("FIRST", AssetType.EQUITY, null, null, null, TRADE_DATE),
                card("SECOND", AssetType.EQUITY, null, null, null, TRADE_DATE));

        // When / Then
        assertThatThrownBy(() -> resolver.resolve(trade()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("FIRST")
                .hasMessageContaining("SECOND");
        assertThat(RefusalFacts.of(() -> resolver.resolve(trade()))).isEqualTo(new RateCardRefusal(RateCardRefusal.Reason.DAYS_OVERLAP, Optional.empty(), List.of(),
                List.of(new RateCardClash("FIRST", "SECOND"))));
    }

    @Test
    void resolve_whenNoCardIsOnFile_isEmptyAndWarns() {
        // Given — a quarter backdated before any rate card was recorded
        givenCandidates();

        // When / Then
        try (LogCapture logs = LogCapture.on(ChargeScheduleResolver.class)) {
            assertThat(resolver.resolve(trade())).isEmpty();
            assertThat(logs.warnings()).singleElement().asString().contains("ZERODHA");
        }
    }

    @Test
    void resolve_whenEveryCandidateIsDisqualified_isEmptyAndWarns() {
        // Given — cards exist for the broker, none of them for this trade
        givenCandidates(card("INTRADAY", AssetType.EQUITY, TradeSegment.INTRADAY, null, null, TRADE_DATE));

        // When / Then
        try (LogCapture logs = LogCapture.on(ChargeScheduleResolver.class)) {
            assertThat(resolver.resolve(trade())).isEmpty();
            assertThat(logs.warnings()).isNotEmpty();
        }
    }

    @Test
    void resolve_cachesTheAnswerForAScope() {
        // Given — rate cards change monthly at most, and this runs per transaction
        givenCandidates(card("EXACT", AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null, TRADE_DATE));

        // When
        resolver.resolve(trade());
        resolver.resolve(trade());

        // Then
        verify(chargeScheduleRepository, times(1)).findUsableByBroker(any());
    }

    @Test
    void resolve_cachesTheAbsenceOfACardToo() {
        // Given — backfilling years of trades through a period with no card must not re-ask on
        // every one of them
        givenCandidates();

        // When
        resolver.resolve(trade());
        resolver.resolve(trade());

        // Then
        verify(chargeScheduleRepository, times(1)).findUsableByBroker(any());
    }

    @Test
    void resolve_whenTheTradesDifferInDayAndScope_readsTheBrokersCardsOnce() {
        // Given — W-701: an import has a new trade date on almost every row
        givenCandidates(card("DELIVERY", null, TradeSegment.DELIVERY, null, null, TRADE_DATE.minusYears(1)),
                card("INTRADAY", null, TradeSegment.INTRADAY, null, null, TRADE_DATE.minusYears(1)));

        // When
        String delivery = codeOf(resolver.resolve(tradeInScope(AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null)));
        String intraday = codeOf(resolver.resolve(tradeInScope(AssetType.EQUITY, TradeSegment.INTRADAY, "NSE", null)));
        resolver.resolve(onDay(TRADE_DATE.minusDays(1)));

        // Then — each is still answered for its own scope
        assertThat(delivery).isEqualTo("DELIVERY");
        assertThat(intraday).isEqualTo("INTRADAY");
        verify(chargeScheduleRepository, times(1)).findUsableByBroker(any());
    }

    @Test
    void resolve_whenACardWasSuperseded_pricesTheDaysOfItsOwnWindowBothEndsIncluded() {
        // Given — a past quarter uploaded long after the rates changed is the normal case (ADR-12)
        ChargeScheduleEntity old = card("OLD", null, null, null, null, TRADE_DATE);
        old.setEndDate(TRADE_DATE.plusDays(9));
        givenCandidates(old, card("NEW", null, null, null, null, TRADE_DATE.plusDays(10)));

        // When / Then
        assertThat(resolver.resolve(onDay(TRADE_DATE.minusDays(1)))).isEmpty();
        assertThat(codeOf(resolver.resolve(onDay(TRADE_DATE)))).isEqualTo("OLD");
        assertThat(codeOf(resolver.resolve(onDay(TRADE_DATE.plusDays(9))))).isEqualTo("OLD");
        assertThat(codeOf(resolver.resolve(onDay(TRADE_DATE.plusDays(10))))).isEqualTo("NEW");
        assertThat(codeOf(resolver.resolve(onDay(TRADE_DATE.plusYears(5))))).isEqualTo("NEW");
    }

    @Test
    void resolve_whenAnAnswerIsFiveMinutesOld_queriesAgain() {
        // Given — W-307: an answer cached while a card change was still uncommitted must not outlive a few minutes
        givenCandidates(card("EXACT", AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null, TRADE_DATE));
        resolver.resolve(trade());

        // When / Then — a second short of the limit it is still held
        now = now.plus(Duration.ofMinutes(5)).minusSeconds(1);
        resolver.resolve(trade());
        verify(chargeScheduleRepository, times(1)).findUsableByBroker(any());

        now = now.plusSeconds(1);
        resolver.resolve(trade());
        verify(chargeScheduleRepository, times(2)).findUsableByBroker(any());
    }

    @Test
    void evictAll_makesTheNextResolutionQueryAgain() {
        // Given — publishing a card has to be visible to the next trade priced
        givenCandidates(card("EXACT", AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null, TRADE_DATE));
        resolver.resolve(trade());

        // When
        resolver.evictAll();
        resolver.resolve(trade());

        // Then
        verify(chargeScheduleRepository, times(2)).findUsableByBroker(any());
    }

    @Test
    void resolve_whenTheOnlyAgreeingCardHasNoRuleForTheEvent_isEmptyAndWarns() {
        // Given -- an unscoped maintenance card agrees with every dimension of the sale, but bills AMC cycles only
        givenCandidates(withRulesFor(card("MAINTENANCE", null, null, null, null, TRADE_DATE), ChargeEvent.AMC_CYCLE));

        // When / Then -- standing in for the missing equity card would read as priced (W-304, G-1)
        try (LogCapture logs = LogCapture.on(ChargeScheduleResolver.class)) {
            assertThat(resolver.resolve(trade())).isEmpty();
            assertThat(logs.warnings()).singleElement().asString().contains("event=SELL");
        }
    }

    @Test
    void resolve_whenAMoreSpecificCardHasNoRuleForTheEvent_fallsBackToOneThatHas() {
        // Given -- the equity card names more, but has no rule for a sale
        givenCandidates(
                withRulesFor(card("EQUITY", AssetType.EQUITY, null, null, null, TRADE_DATE), ChargeEvent.AMC_CYCLE),
                card("GENERIC", null, null, null, null, TRADE_DATE));

        // When / Then
        assertThat(codeOf(resolver.resolve(trade()))).isEqualTo("GENERIC");
    }

    @Test
    void resolve_whenTheCardsOnlyRuleForTheEventIsInactive_isEmpty() {
        // Given -- a switched-off rule prices nothing, so it does not make the card cover the sale
        ChargeScheduleEntity switchedOff = card("EXACT", AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null, TRADE_DATE);
        switchedOff.getRules().getFirst().setActive(false);
        givenCandidates(switchedOff);

        // When / Then
        assertThat(resolver.resolve(trade())).isEmpty();
    }

    @Test
    void resolve_keepsEventsApartInTheCache() {
        // Given -- one scope and date, a card per event
        givenCandidates(
                withRulesFor(card("MAINTENANCE", null, null, null, null, TRADE_DATE), ChargeEvent.AMC_CYCLE),
                card("EXACT", AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null, TRADE_DATE));

        // When
        String cycle = codeOf(resolver.resolve(tradeOn(ChargeEvent.AMC_CYCLE)));
        String sale = codeOf(resolver.resolve(trade()));

        // Then -- a key without the event would answer the sale from the cycle
        assertThat(cycle).isEqualTo("MAINTENANCE");
        assertThat(sale).isEqualTo("EXACT");
    }

    // ---------------------------------------------------------------- the statutory card (D-380, D-381)

    @Test
    void resolveStatutory_selectsTheMostSpecificAgreeingCardWithNoBroker() {
        // Given
        givenStatutoryCandidates(
                statutoryCard("ANY", null, null, TRADE_DATE),
                statutoryCard("EQ_DELIVERY", AssetType.EQUITY, TradeSegment.DELIVERY, TRADE_DATE),
                statutoryCard("EQ_INTRADAY", AssetType.EQUITY, TradeSegment.INTRADAY, TRADE_DATE));

        // When / Then
        assertThat(codeOf(resolver.resolveStatutory(trade()))).isEqualTo("EQ_DELIVERY");
    }

    @Test
    void resolveStatutory_whenTwoCardsAreIndistinguishable_isRejectedNamingBoth() {
        // Given
        givenStatutoryCandidates(
                statutoryCard("FIRST", AssetType.EQUITY, null, TRADE_DATE),
                statutoryCard("SECOND", AssetType.EQUITY, null, TRADE_DATE));

        // When / Then
        assertThatThrownBy(() -> resolver.resolveStatutory(trade()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("statutory")
                .hasMessageContaining("FIRST")
                .hasMessageContaining("SECOND");
        assertThat(RefusalFacts.of(() -> resolver.resolveStatutory(trade()))).isEqualTo(new RateCardRefusal(RateCardRefusal.Reason.DAYS_OVERLAP, Optional.empty(), List.of(),
                List.of(new RateCardClash("FIRST", "SECOND"))));
    }

    @Test
    void resolveStatutory_whenNoneIsOnFile_isEmptyWithoutAWarning() {
        // Given — none ships until W-163b, so absence is not news
        givenStatutoryCandidates();

        // When / Then
        try (LogCapture logs = LogCapture.on(ChargeScheduleResolver.class)) {
            assertThat(resolver.resolveStatutory(trade())).isEmpty();
            assertThat(logs.warnings()).isEmpty();
        }
    }

    @Test
    void resolveStatutory_isCachedApartFromTheBrokersCardAndEvictedWithIt() {
        // Given — a broker's card and a statutory card for the same trade
        givenCandidates(card("BROKER", AssetType.EQUITY, TradeSegment.DELIVERY, null, null, TRADE_DATE));
        givenStatutoryCandidates(statutoryCard("LAW", AssetType.EQUITY, TradeSegment.DELIVERY, TRADE_DATE));

        // When
        String broker = codeOf(resolver.resolve(trade()));
        String statutory = codeOf(resolver.resolveStatutory(trade()));
        resolver.resolveStatutory(trade());
        resolver.evictAll();
        resolver.resolveStatutory(trade());

        // Then — neither answers for the other; cached once, asked again after eviction
        assertThat(broker).isEqualTo("BROKER");
        assertThat(statutory).isEqualTo("LAW");
        verify(chargeScheduleRepository, times(2)).findUsableStatutory();
    }

    @Test
    void resolveStatutory_whenTheOnlyAgreeingCardHasNoRuleForTheEvent_isEmpty() {
        // Given -- the account card taxes AMC cycles only; no statutory card covers the sale
        givenStatutoryCandidates(withRulesFor(statutoryCard("ACCOUNT", null, null, TRADE_DATE), ChargeEvent.AMC_CYCLE));

        // When / Then -- reported as a missing statutory card, not as the law charging nothing
        assertThat(resolver.resolveStatutory(trade())).isEmpty();
    }

    // ---------------------------------------------------------------- the kind of instrument (W-651)

    @Test
    void resolveStatutory_whenACardNamesTheKindTraded_prefersItToTheSameCardWithout() {
        // Given
        givenStatutoryCandidates(statutoryCard("SHARE", AssetType.EQUITY, TradeSegment.DELIVERY, TRADE_DATE), etfCard("ETF"));

        // When / Then
        assertThat(codeOf(resolver.resolveStatutory(tradeOf(InstrumentKind.EXCHANGE_TRADED_FUND)))).isEqualTo("ETF");
    }

    @Test
    void resolveStatutory_whenTheKindIsAnotherOrNotOnFile_neverChoosesTheCardNamingOne() {
        // Given — the kind's card alone, so nothing else could win over it
        givenStatutoryCandidates(etfCard("ETF"));

        // When / Then
        assertThat(resolver.resolveStatutory(tradeOf(InstrumentKind.COMPANY_SHARE))).isEmpty();
        assertThat(resolver.resolveStatutory(trade())).isEmpty();
    }

    @Test
    void resolve_whenAPlanOrAnExchangeIsNamed_outranksTheKind() {
        // Given — 8 for the exchange beats 4+2+1; 16 for the plan beats them all
        ChargeScheduleEntity ofTheKind = etfCard("ETF");
        ofTheKind.setBrokerName(BrokerName.ZERODHA);
        ChargeScheduleEntity onTheExchange = card("EXCHANGE", null, null, "NSE", null, TRADE_DATE);
        ChargeScheduleEntity onThePlan = card("PLAN", null, null, null, "PLAN_A", TRADE_DATE);
        givenCandidates(ofTheKind, onTheExchange, onThePlan);
        Map<String, Object> etf = Map.of(ChargeContext.INSTRUMENT_KIND, InstrumentKind.EXCHANGE_TRADED_FUND);

        // When / Then
        assertThat(codeOf(resolver.resolve(tradeOf(InstrumentKind.EXCHANGE_TRADED_FUND)))).isEqualTo("EXCHANGE");
        assertThat(codeOf(resolver.resolve(tradeInScope(AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", "PLAN_A").withAttributes(etf))))
                .isEqualTo("PLAN");
    }

    @Test
    void resolveStatutory_keepsKindsApartInTheCache() {
        // Given — a share and a fund's unit of one scope and date
        givenStatutoryCandidates(statutoryCard("SHARE", AssetType.EQUITY, TradeSegment.DELIVERY, TRADE_DATE), etfCard("ETF"));

        // When
        String share = codeOf(resolver.resolveStatutory(tradeOf(InstrumentKind.COMPANY_SHARE)));
        String fund = codeOf(resolver.resolveStatutory(tradeOf(InstrumentKind.EXCHANGE_TRADED_FUND)));

        // Then
        assertThat(share).isEqualTo("SHARE");
        assertThat(fund).isEqualTo("ETF");
    }

    private static ChargeContext onDay(LocalDate day) {
        ChargeContext trade = trade();
        return new ChargeContext(trade.email(), trade.transactionId(), trade.orderId(), trade.stockCode(), trade.accountHolderId(),
                trade.brokerName(), trade.assetType(), trade.segment(), trade.exchange(), trade.planCode(), trade.event(), day,
                trade.corporateActionType(), trade.quantity(), trade.price(), trade.lotSize(), trade.baseAmounts(), trade.lots(),
                trade.attributes());
    }

    private static ChargeContext tradeOf(InstrumentKind kind) {
        return trade().withAttributes(Map.of(ChargeContext.INSTRUMENT_KIND, kind));
    }

    private static ChargeScheduleEntity etfCard(String code) {
        ChargeScheduleEntity schedule = statutoryCard(code, AssetType.EQUITY, TradeSegment.DELIVERY, TRADE_DATE);
        schedule.setInstrumentKind(InstrumentKind.EXCHANGE_TRADED_FUND);
        return schedule;
    }

    private static ChargeScheduleEntity withRulesFor(ChargeScheduleEntity schedule, ChargeEvent event) {
        ChargeRule onlyRule = rule(schedule.getScheduleCode(), ChargeBasis.TURNOVER);
        onlyRule.setEvents(Set.of(event));
        schedule.setRules(List.of(onlyRule));
        return schedule;
    }

    private void givenStatutoryCandidates(ChargeScheduleEntity... candidates) {
        when(chargeScheduleRepository.findUsableStatutory()).thenReturn(List.of(candidates));
    }

    private static ChargeScheduleEntity statutoryCard(
            String code, AssetType assetType, TradeSegment segment, LocalDate startDate) {
        ChargeScheduleEntity schedule = card(code, assetType, segment, null, null, startDate);
        schedule.setBrokerName(null);
        return schedule;
    }

    private void givenCandidates(ChargeScheduleEntity... candidates) {
        when(chargeScheduleRepository.findUsableByBroker(BrokerName.ZERODHA))
                .thenReturn(List.of(candidates));
    }

    private static String codeOf(Optional<ChargeScheduleEntity> resolved) {
        return resolved.map(ChargeScheduleEntity::getScheduleCode).orElse(null);
    }

    private static ChargeScheduleEntity card(String code, AssetType assetType, TradeSegment segment,
                                             String exchange, String planCode, LocalDate startDate) {
        ChargeScheduleEntity schedule = new ChargeScheduleEntity();
        schedule.setId("id-" + code);
        schedule.setScheduleCode(code);
        schedule.setBrokerName(BrokerName.ZERODHA);
        schedule.setAssetType(assetType);
        schedule.setSegment(segment);
        schedule.setExchange(exchange);
        schedule.setPlanCode(planCode);
        schedule.setStartDate(startDate);
        schedule.setRules(List.of(rule("BROKERAGE", ChargeBasis.TURNOVER)));
        return schedule;
    }
}
