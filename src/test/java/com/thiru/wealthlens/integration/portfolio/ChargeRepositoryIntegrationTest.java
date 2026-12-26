package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeCategory;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeSide;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeHistoryFilter;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.charges.service.ChargeScheduleService;
import com.thiru.wealthlens.portfolio.charges.service.ChargeTotalsService;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

/**
 * Verifies the charge entities map and the repository queries execute against a real PostgreSQL.
 *
 * <p>Written now rather than with the rest of the integration tier, because two of these queries
 * are the sort that fail silently: a parameter substituted into a field name, and a status
 * predicate whose whole purpose is to keep historical rate cards resolvable.
 */
class ChargeRepositoryIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "charges@example.com";
    private static final LocalDate IN_2024 = LocalDate.of(2024, 6, 15);

    @Autowired
    private ChargeScheduleRepository scheduleRepository;

    @Autowired
    private ChargeScheduleService scheduleService;

    @Autowired
    private UserChargeService userChargeService;

    @Autowired
    private ChargeTotalsService chargeTotalsService;

    @Autowired
    private ChargeInstrumentRepository instrumentRepository;

    @Autowired
    private UserChargeRepository userChargeRepository;

    /**
     * The application seeds its shipped rate cards at startup, and this class asserts over exactly
     * the cards it writes. Clearing first makes that true whatever ran before it.
     */
    @BeforeEach
    void clearShippedRateCards() {
        chargeScheduleRepository.deleteAll();
        chargeInstrumentRepository.deleteAll();
    }

    @Test
    void schedule_roundTripsWithItsEmbeddedRules() {
        // Given
        ChargeScheduleEntity schedule = schedule("RT_CARD", LocalDate.of(2024, 1, 1), null);
        schedule.setRules(List.of(sttRule(), gstRule()));

        // When
        scheduleRepository.save(schedule);
        ChargeScheduleEntity found = scheduleRepository.findByScheduleCode("RT_CARD").orElseThrow();

        // Then
        assertThat(found.getRules()).hasSize(2);
        ChargeRule gst = found.getRules().get(1);
        assertThat(gst.getBaseCodes()).containsExactly("BROKERAGE", "EXCHANGE_TXN");
        assertThat(gst.getBasis()).isEqualTo(ChargeBasis.DERIVED);
        assertThat(gst.getEvents()).containsExactlyInAnyOrder(ChargeEvent.BUY, ChargeEvent.SELL);
        assertMoney(18.0, gst.getRate());
    }

    @Test
    void findByBroker_whenCardsShareAStartDate_ordersByScheduleCode() {
        // Given — the tie saved in the reverse of code order, so an order by start date alone returns it as saved
        scheduleRepository.save(schedule("TIE_Z", LocalDate.of(2026, 3, 1), null));
        scheduleRepository.save(schedule("OLDER", LocalDate.of(2025, 1, 1), LocalDate.of(2026, 2, 28)));
        scheduleRepository.save(schedule("TIE_A", LocalDate.of(2026, 3, 1), null));

        // When
        List<ChargeScheduleEntity> cards = scheduleService.findByBroker(BrokerName.ZERODHA);

        // Then — newest start first, a shared start in code order (W-411)
        assertThat(cards).extracting(ChargeScheduleEntity::getScheduleCode).containsExactly("TIE_A", "TIE_Z", "OLDER");
    }

    @Test
    void findUsableByBroker_whenCardsAreClosedOrMarkedSuperseded_readsThemWithTheCurrentOne() {
        // Given — a past quarter is priced by the card of its day (ADR-12), and a maintainer may have set SUPERSEDED believing it
        // correct. The predicate is != INACTIVE precisely so that this does not silently charge zero.
        scheduleRepository.save(schedule("OLD_CARD", LocalDate.of(2024, 1, 1), LocalDate.of(2024, 6, 30)));
        ChargeScheduleEntity marked = schedule("MARKED_CARD", LocalDate.of(2024, 7, 1), LocalDate.of(2024, 12, 31));
        marked.setStatus(EntityStatus.SUPERSEDED);
        scheduleRepository.save(marked);
        scheduleRepository.save(schedule("NEW_CARD", LocalDate.of(2025, 1, 1), null));

        // When / Then
        assertThat(scheduleRepository.findUsableByBroker(BrokerName.ZERODHA)).extracting(ChargeScheduleEntity::getScheduleCode)
                .containsExactlyInAnyOrder("OLD_CARD", "MARKED_CARD", "NEW_CARD");
    }

    @Test
    void findUsable_whenACardIsInactive_leavesItOut() {
        // Given — INACTIVE means entered in error, so unusable for any date
        ChargeScheduleEntity retracted = schedule("BAD_CARD", LocalDate.of(2024, 1, 1), null);
        retracted.setStatus(EntityStatus.INACTIVE);
        scheduleRepository.save(retracted);
        ChargeScheduleEntity retractedLaw = schedule("BAD_LAW", LocalDate.of(2024, 1, 1), null);
        retractedLaw.setBrokerName(null);
        retractedLaw.setStatus(EntityStatus.INACTIVE);
        scheduleRepository.save(retractedLaw);

        // When / Then
        assertThat(scheduleRepository.findUsableByBroker(BrokerName.ZERODHA)).isEmpty();
        assertThat(scheduleRepository.findUsableStatutory()).isEmpty();
    }

    @Test
    void findUsableStatutory_readsOnlyTheCardsNamingNoBroker() {
        // Given
        scheduleRepository.save(schedule("BROKER_CARD", LocalDate.of(2024, 1, 1), null));
        ChargeScheduleEntity law = schedule("LAW", LocalDate.of(2024, 1, 1), null);
        law.setBrokerName(null);
        scheduleRepository.save(law);

        // When / Then
        assertThat(scheduleRepository.findUsableStatutory()).extracting(ChargeScheduleEntity::getScheduleCode).containsExactly("LAW");
        assertThat(scheduleRepository.findUsableByBroker(BrokerName.ZERODHA)).extracting(ChargeScheduleEntity::getScheduleCode)
                .containsExactly("BROKER_CARD");
    }

    @Test
    void findByVerifiedOnIsNullOrVerifiedOnBefore_findsUncheckedAndStaleCardsAlike() {
        // Given — three states the worklist has to tell apart: never checked, checked long ago, and
        // checked recently. The middle one is why the query grew a horizon: a verifiedOn date that
        // never expires makes rate verification a one-off, and rates move without asking.
        scheduleRepository.save(schedule("UNVERIFIED", LocalDate.of(2024, 1, 1), null));

        ChargeScheduleEntity stale = schedule("STALE", LocalDate.of(2024, 1, 1), null);
        stale.setBrokerName(BrokerName.UPSTOX);
        stale.setVerifiedOn(LocalDate.now().minusDays(200));
        scheduleRepository.save(stale);

        ChargeScheduleEntity fresh = schedule("FRESH", LocalDate.of(2024, 1, 1), null);
        fresh.setBrokerName(BrokerName.FYERS);
        fresh.setVerifiedOn(LocalDate.now().minusDays(1));
        scheduleRepository.save(fresh);

        // When
        List<ChargeScheduleEntity> worklist =
                scheduleRepository.findByVerifiedOnIsNullOrVerifiedOnBefore(LocalDate.now().minusDays(90));

        // Then
        assertThat(worklist).extracting(ChargeScheduleEntity::getScheduleCode)
                .containsExactlyInAnyOrder("UNVERIFIED", "STALE")
                .doesNotContain("FRESH");
    }

    @Test
    void instrumentProfile_resolvesTheVersionInForceOnTheTradeDate() {
        // Given — an AMC revised the exit load at the start of 2025
        instrumentRepository.save(instrument("HDFCFLEXI", LocalDate.of(2023, 1, 1), LocalDate.of(2024, 12, 31)));
        instrumentRepository.save(instrument("HDFCFLEXI", LocalDate.of(2025, 1, 1), null));

        // When
        List<ChargeInstrumentEntity> candidates = instrumentRepository.findCandidates("HDFCFLEXI", IN_2024);

        // Then — a redemption backdated into the old window uses the load in force then
        assertThat(candidates).hasSize(1);
        assertThat(candidates.get(0).getEndDate()).isEqualTo(LocalDate.of(2024, 12, 31));
        // findOpenProfile was removed as dead code; the property it proved is the stored endDate.
        assertThat(instrumentRepository.findByStockCodeAndStartDate("HDFCFLEXI", LocalDate.of(2025, 1, 1))
                .orElseThrow().getEndDate()).isNull();
    }

    @Test
    void existsChargeForScripOnDate_whenSameHolderAlreadyCharged_isTrue() {
        // Given
        userChargeRepository.save(userCharge("txn-1", "self", "RELIANCE", Map.of("DP", 13.5)));

        // When / Then
        assertThat(userChargeRepository.existsChargeForScripOnDate(
                EMAIL, holderId(EMAIL, "self"), BrokerName.ZERODHA, "RELIANCE", IN_2024, "DP")).isTrue();
    }

    @Test
    void existsChargeForScripOnDate_whenDifferentHolder_isFalse() {
        // Given — a depository charge is levied per demat account, so another holder's charge
        // must not suppress this one
        userChargeRepository.save(userCharge("txn-1", "self", "RELIANCE", Map.of("DP", 13.5)));

        // When / Then
        assertThat(userChargeRepository.existsChargeForScripOnDate(
                EMAIL, holderId(EMAIL, "spouse"), BrokerName.ZERODHA, "RELIANCE", IN_2024, "DP")).isFalse();
    }

    @Test
    void existsChargeForScripOnDate_whenTheChargeCodeIsAbsent_isFalse() {
        // Given — a sell that attracted brokerage but no depository charge
        userChargeRepository.save(userCharge("txn-1", "self", "RELIANCE", Map.of("BROKERAGE", 20.0)));

        // When / Then — proves the parameter substituted into the field path actually binds
        assertThat(userChargeRepository.existsChargeForScripOnDate(
                EMAIL, holderId(EMAIL, "self"), BrokerName.ZERODHA, "RELIANCE", IN_2024, "DP")).isFalse();
    }

    @Test
    void userCharge_transactionIdIsUnique() {
        // Given
        userChargeRepository.save(userCharge("txn-dup", "self", "RELIANCE", Map.of("DP", 13.5)));

        // When / Then — the unique index is what makes a re-uploaded quarter idempotent
        assertThatThrownBy(() -> userChargeRepository.save(userCharge("txn-dup", "self", "TCS", Map.of("DP", 13.5))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findByEmailAndResolutionIn_findsRowsWhoseChargesCouldNotBeAssessed() {
        // Given
        userChargeRepository.save(userCharge("txn-ok", "self", "RELIANCE", Map.of("DP", 13.5)));
        UserChargeEntity gap = userCharge("txn-gap", "self", "TCS", Map.of());
        gap.setResolution(ChargeResolution.NO_SCHEDULE);
        userChargeRepository.save(gap);

        // When / Then — a missing charge is queryable, not merely logged
        assertThat(userChargeRepository.findByEmailAndResolutionInOrderByTransactionDateDescIdAsc(
                EMAIL, List.of(ChargeResolution.NO_SCHEDULE, ChargeResolution.NO_INSTRUMENT_PROFILE)))
                .extracting(UserChargeEntity::getTransactionId).containsExactly("txn-gap");
    }


    private static ChargeScheduleEntity schedule(String code, LocalDate from, LocalDate to) {
        ChargeScheduleEntity schedule = new ChargeScheduleEntity();
        schedule.setScheduleCode(code);
        schedule.setBrokerName(BrokerName.ZERODHA);
        schedule.setAssetType(AssetType.EQUITY);
        schedule.setSegment(TradeSegment.DELIVERY);
        schedule.setStartDate(from);
        schedule.setEndDate(to);
        schedule.setStatus(EntityStatus.ACTIVE);
        return schedule;
    }

    private static ChargeInstrumentEntity instrument(String stockCode, LocalDate from, LocalDate to) {
        ChargeInstrumentEntity instrument = new ChargeInstrumentEntity();
        instrument.setStockCode(stockCode);
        instrument.setAssetType(AssetType.MUTUAL_FUND);
        instrument.setEquityOriented(true);
        instrument.setStartDate(from);
        instrument.setEndDate(to);
        instrument.setStatus(EntityStatus.ACTIVE);
        return instrument;
    }

    @Test
    void findHistory_whenTradesShareADate_ordersById() {
        // Given — one trade date, saved in the reverse of id order
        for (String id : List.of("uc-c", "uc-b", "uc-a")) {
            UserChargeEntity charge = userCharge("t-" + id, null, "INFY", Map.of("BROKERAGE", 1.0));
            charge.setId(id);
            userChargeRepository.save(charge);
        }

        // When
        List<UserChargeEntity> history = userChargeService.findHistory(EMAIL);

        // Then — the paged history's rule (D-861 C3a) on the unpaged list too (W-412)
        assertThat(history).extracting(UserChargeEntity::getId).containsExactly("uc-a", "uc-b", "uc-c");
    }

    @Test
    void searchHistory_whenTheTextIsInTheStockTradeBrokerOrCard_findsTheRowWhateverItsCase() {
        // Given — one row for each place the text is looked for, and one that holds it nowhere
        userChargeRepository.save(searched("s-stock", "ABCFIN", "t-1", BrokerName.ZERODHA, "CARD_1", IN_2024));
        userChargeRepository.save(searched("s-trade", "INFY", "t-abc-2", BrokerName.ZERODHA, "CARD_1", IN_2024));
        userChargeRepository.save(searched("s-card", "TCS", "t-3", BrokerName.ZERODHA, "ABC_2024", IN_2024.plusDays(1)));
        userChargeRepository.save(searched("s-broker", "ITC", "t-4", BrokerName.UPSTOX, "CARD_1", IN_2024));

        // When / Then — newest first, then by id
        assertThat(found(null, null, " abc ")).containsExactly("s-card", "s-stock", "s-trade");
        assertThat(found(null, null, "upst")).containsExactly("s-broker");
        assertThat(found(null, null, "nowhere")).isEmpty();
        assertThat(found(IN_2024, IN_2024, "ABC")).containsExactly("s-stock", "s-trade");
        assertThat(found(null, null, "  ")).hasSize(4);
    }

    @Test
    void searchHistory_whenTheTextHoldsAWildcard_readsItAsALetter() {
        // Given
        userChargeRepository.save(searched("s-under", "A_B", "t-1", BrokerName.ZERODHA, "CARD-1", IN_2024));
        userChargeRepository.save(searched("s-plain", "AXB", "t-2", BrokerName.ZERODHA, "CARD-1", IN_2024));

        // When / Then
        assertThat(found(null, null, "a_b")).containsExactly("s-under");
        assertThat(found(null, null, "%")).isEmpty();
    }

    @Test
    void searchHistory_whenMatchesFillMoreThanAPage_pagesOverTheMatchesAlone() {
        // Given — a row of another asset type and one of another user, both holding the text
        for (int trade = 1; trade <= 3; trade++) {
            userChargeRepository.save(searched("s-" + trade, "INFY", "t-" + trade, BrokerName.ZERODHA, "CARD", IN_2024));
        }
        UserChargeEntity fund = searched("s-fund", "INFY", "t-9", BrokerName.ZERODHA, "CARD", IN_2024);
        fund.setAssetType(AssetType.MUTUAL_FUND);
        userChargeRepository.save(fund);
        UserChargeEntity another = searched("s-another", "INFY", "t-10", BrokerName.ZERODHA, "CARD", IN_2024);
        another.setEmail("another@example.com");
        userChargeRepository.save(another);

        // When
        Page<UserChargeEntity> second = userChargeService.searchHistory(EMAIL,
                new ChargeHistoryFilter(null, null, AssetType.EQUITY, null, "infy", null, null), PageRequest.of(1, 2));

        // Then
        assertThat(second.getTotalElements()).isEqualTo(3);
        assertThat(second.getContent()).extracting(UserChargeEntity::getId).containsExactly("s-3");
    }

    private List<String> found(LocalDate from, LocalDate to, String text) {
        return userChargeService.searchHistory(EMAIL, new ChargeHistoryFilter(from, to, null, null, text, false, null),
                PageRequest.of(0, 50)).map(UserChargeEntity::getId).getContent();
    }

    private UserChargeEntity searched(String id, String stockCode, String transactionId, BrokerName broker, String scheduleCode,
            LocalDate tradeDate) {
        UserChargeEntity charge = userCharge(transactionId, null, stockCode, Map.of("BROKERAGE", 1.0));
        charge.setId(id);
        charge.setBrokerName(broker);
        charge.setScheduleCode(scheduleCode);
        charge.setTransactionDate(tradeDate);
        return charge;
    }

    @Test
    void findGaps_whenTradesShareADate_ordersNewestFirstThenById() {
        // Given — two gaps on one date and one earlier, saved out of order
        userChargeRepository.save(gap("gap-z", IN_2024));
        userChargeRepository.save(gap("gap-a", IN_2024.minusYears(1)));
        userChargeRepository.save(gap("gap-y", IN_2024));

        // When
        List<UserChargeEntity> gaps = userChargeService.findGaps(EMAIL);

        // Then
        assertThat(gaps).extracting(UserChargeEntity::getId).containsExactly("gap-y", "gap-z", "gap-a");
    }

    @Test
    void searchHistory_whenOnlyGapsAreAsked_pagesOverTheGapsWithinTheOtherFilters() {
        // Given — three gaps, one a year earlier, a priced row, and another user's gap
        userChargeRepository.save(gap("gap-a", IN_2024));
        userChargeRepository.save(gap("gap-b", IN_2024));
        userChargeRepository.save(gap("gap-old", IN_2024.minusYears(1)));
        userChargeRepository.save(searched("priced", "INFY", "t-priced", BrokerName.ZERODHA, "CARD", IN_2024));
        UserChargeEntity another = gap("gap-another", IN_2024);
        another.setEmail("another@example.com");
        userChargeRepository.save(another);

        // When / Then
        assertThat(gapsFound(null, null, null)).containsExactly("gap-a", "gap-b", "gap-old");
        assertThat(gapsFound(IN_2024, IN_2024, " ")).containsExactly("gap-a", "gap-b");
        assertThat(gapsFound(null, null, "t-gap-b")).containsExactly("gap-b");
        Page<UserChargeEntity> second = userChargeService.searchHistory(EMAIL,
                new ChargeHistoryFilter(null, null, null, null, null, true, null), PageRequest.of(1, 2));
        assertThat(second.getTotalElements()).isEqualTo(3);
        assertThat(second.getContent()).extracting(UserChargeEntity::getId).containsExactly("gap-old");
    }

    @Test
    void searchHistory_whenOneHolderIsAsked_keepsTheirRowsAndTheTotalsAgree() {
        // Given — Ravi's two trades, one of them a gap, and one of the caller's own; ₹1 charged on each
        UserChargeEntity priced = searched("ravi-1", "INFY", "t-1", BrokerName.ZERODHA, "CARD", IN_2024);
        priced.setAccountHolderId(holderId(EMAIL, "Ravi"));
        UserChargeEntity gap = gap("ravi-2", IN_2024);
        gap.setAccountHolderId(holderId(EMAIL, "Ravi"));
        UserChargeEntity own = searched("own-1", "INFY", "t-3", BrokerName.ZERODHA, "CARD", IN_2024);
        userChargeRepository.saveAll(List.of(priced, gap, own));
        ChargeHistoryFilter ravi = new ChargeHistoryFilter(null, null, null, holderId(EMAIL, "Ravi"), null, null, null);
        ChargeHistoryFilter ravisGaps = new ChargeHistoryFilter(null, null, null, holderId(EMAIL, "Ravi"), null, true, null);
        ChargeHistoryFilter searched = new ChargeHistoryFilter(null, null, null, null, "t-3", null, null);

        // When / Then
        assertThat(idsOf(ravi)).containsExactly("ravi-1", "ravi-2");
        assertThat(idsOf(ravisGaps)).containsExactly("ravi-2");
        assertThat(chargeTotalsService.totals(EMAIL, ravi).charges()).isEqualTo(2);
        assertThat(chargeTotalsService.totals(EMAIL, ravisGaps).charges()).isEqualTo(1);
        assertThat(chargeTotalsService.totals(EMAIL, searched).charges()).isEqualTo(1);
        assertThat(chargeTotalsService.totals(EMAIL, new ChargeHistoryFilter(null, null, null, " ", " ", null, null)).charges()).isEqualTo(3);
    }

    private List<String> idsOf(ChargeHistoryFilter filter) {
        return userChargeService.searchHistory(EMAIL, filter, PageRequest.of(0, 50)).map(UserChargeEntity::getId).getContent();
    }

    private List<String> gapsFound(LocalDate from, LocalDate to, String text) {
        return userChargeService.searchHistory(EMAIL, new ChargeHistoryFilter(from, to, null, null, text, true, null),
                PageRequest.of(0, 50)).map(UserChargeEntity::getId)
                .getContent();
    }

    private UserChargeEntity gap(String id, LocalDate tradeDate) {
        UserChargeEntity charge = userCharge("t-" + id, null, "INFY", Map.of("BROKERAGE", 1.0));
        charge.setId(id);
        charge.setTransactionDate(tradeDate);
        charge.setResolution(ChargeResolution.NO_SCHEDULE);
        return charge;
    }

    private UserChargeEntity userCharge(String transactionId, String holder, String stockCode,
                                               Map<String, Double> amountByCode) {
        UserChargeEntity charge = new UserChargeEntity();
        charge.setEmail(EMAIL);
        charge.setAccountHolderId(holder == null ? ownHolderId(EMAIL) : holderId(EMAIL, holder));
        charge.setBrokerName(BrokerName.ZERODHA);
        charge.setAssetType(AssetType.EQUITY);
        charge.setStockCode(stockCode);
        charge.setTransactionId(transactionId);
        charge.setEvent(ChargeEvent.SELL);
        charge.setTransactionDate(IN_2024);
        charge.setResolution(ChargeResolution.RESOLVED);
        charge.setAmountByCode(amountByCode);
        charge.setTotalCharges(amountByCode.values().stream().mapToDouble(Double::doubleValue).sum());
        return charge;
    }

    private static ChargeRule sttRule() {
        ChargeRule rule = new ChargeRule();
        rule.setCode("STT");
        rule.setCategory(ChargeCategory.STATUTORY);
        rule.setBasis(ChargeBasis.TURNOVER);
        rule.setSide(ChargeSide.BOTH);
        rule.setEvents(Set.of(ChargeEvent.BUY, ChargeEvent.SELL));
        rule.setRate(0.1);
        rule.setOrder(20);
        rule.setActive(true);
        return rule;
    }

    private static ChargeRule gstRule() {
        ChargeRule rule = new ChargeRule();
        rule.setCode("GST");
        rule.setCategory(ChargeCategory.TAX);
        rule.setBasis(ChargeBasis.DERIVED);
        rule.setSide(ChargeSide.BOTH);
        rule.setEvents(Set.of(ChargeEvent.BUY, ChargeEvent.SELL));
        rule.setRate(18.0);
        rule.setBaseCodes(List.of("BROKERAGE", "EXCHANGE_TXN"));
        rule.setOrder(100);
        rule.setActive(true);
        return rule;
    }
}
