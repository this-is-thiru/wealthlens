package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.profitloss.service.AnalyticsService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.TestPropertySource;

/** Which entries each part of a filter keeps, as the database picks them, and that it reads no other row (W-956). */
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class HoldingEntryFilterIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "entry-filter@example.com";
    private static final String OTHER = "other-entry-filter@example.com";
    private static final LocalDate JAN_1 = LocalDate.of(2025, 1, 1);

    @Autowired
    private HoldingLedger ledger;

    @Autowired
    private AnalyticsService analyticsService;

    @Autowired
    private SecurityMovementRepository movements;

    @Autowired
    private CustodyTransferRepository transfers;

    @Autowired
    private InstrumentRepository instruments;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String self;
    private String mother;

    /** A buy at Zerodha, an allotment at Fyers and a move from Zerodha to Upstox, a day apart, beside another user's buy. */
    @BeforeEach
    void recordOneEntryOfEachKind() {
        haveAccounts(EMAIL, OTHER);
        self = ownHolderId(EMAIL);
        mother = holderId(EMAIL, "Mother");
        registerIsins("ACME", "OTHER");
        trade(EMAIL, "trade", self, JAN_1, null);
        movement("movement", false);
        transfer("transfer", false);
        trade(OTHER, "theirs", ownHolderId(OTHER), JAN_1, null);
    }

    @Test
    void entriesOf_whenNothingIsAsked_areTheUsersLiveOnesOldestFirst() {
        // Given
        removeOneOfEachKind();

        // When / Then
        assertThat(ledger.entriesOf(EMAIL)).extracting(HoldingEntry::id).containsExactly("trade", "movement", "transfer");
        assertThat(removed(HoldingEntryFilter.everything()))
                .containsExactlyInAnyOrder("removed-trade", "removed-movement", "removed-transfer");
        assertThat(removed(HoldingEntryFilter.ofHolder(Optional.of(mother)))).containsExactly("removed-movement");
    }

    @Test
    void entriesOf_whenTradesShareADay_keepTheOrderTheyWereEntered() {
        // Given: entered later, with ids that sort before the first
        trade(EMAIL, "b-second", self, JAN_1, null);
        trade(EMAIL, "a-third", self, JAN_1, null);

        // When / Then
        assertThat(kept(HoldingEntryFilter.tradesOf(Optional.empty(), Optional.empty()))).containsExactly("trade", "b-second", "a-third");
    }

    @Test
    void entriesOf_whenABrokerIsAsked_keepATransferFromOrToIt() {
        // When / Then
        assertThat(kept(at(BrokerName.ZERODHA))).containsExactly("trade", "transfer");
        assertThat(kept(at(BrokerName.UPSTOX))).containsExactly("transfer");
        assertThat(kept(at(BrokerName.FYERS))).containsExactly("movement");
    }

    @Test
    void entriesOf_whenAHolderAStockOrAKindIsAsked_keepItsEntriesAlone() {
        // When / Then
        assertThat(kept(HoldingEntryFilter.ofHolder(Optional.of(mother)))).containsExactly("movement");
        assertThat(kept(HoldingEntryFilter.ofAccount(BrokerName.ZERODHA, mother))).isEmpty();
        assertThat(kept(new HoldingEntryFilter("ACME", null, null, null, null, null, null, null, null, null))).containsExactly("trade", "transfer");
        assertThat(kept(new HoldingEntryFilter(null, null, null, HoldingEntryKind.TRANSFER, null, null, null, null, null, null)))
                .containsExactly("transfer");
        assertThat(kept(new HoldingEntryFilter("ACME", BrokerName.ZERODHA, self, HoldingEntryKind.TRADE, JAN_1, JAN_1, null, null, null, null)))
                .containsExactly("trade");
    }

    @Test
    void entriesOf_whenAPeriodIsAsked_keepBothItsEnds() {
        // When / Then
        assertThat(kept(between(JAN_1.plusDays(1), JAN_1.plusDays(2)))).containsExactly("movement", "transfer");
        assertThat(kept(HoldingEntryFilter.tradesOf(Optional.of(self), Optional.of(new DatePeriod(JAN_1, JAN_1.plusDays(9))))))
                .containsExactly("trade");
        assertThat(kept(HoldingEntryFilter.tradesOf(Optional.empty(), Optional.of(new DatePeriod(JAN_1.plusDays(1), JAN_1.plusDays(9))))))
                .isEmpty();
    }

    @Test
    void entriesOf_whenOnlyOneEndOfThePeriodIsGiven_isRefused() {
        // Given
        HoldingEntryFilter sinceJanuary = between(JAN_1, null);

        // When / Then
        assertThatThrownBy(() -> ledger.entriesOf(EMAIL, sinceJanuary)).isInstanceOf(BadRequestException.class)
                .hasMessage("A date range needs both from and to, or neither");
    }

    @Test
    void entriesOf_whenTextIsTyped_keepTheStocksWhoseCodeOrNameHoldsEveryWord() {
        // When / Then: ACME is "Acme Paints Ltd", OTHER has no name on file; % and _ are letters like any other
        assertThat(kept(searching("  PAINT acm "))).containsExactly("trade", "transfer");
        assertThat(kept(searching("oth"))).containsExactly("movement");
        assertThat(kept(searching("paint other"))).isEmpty();
        assertThat(kept(searching("a%e"))).isEmpty();
        assertThat(kept(searching(" "))).hasSize(3);
    }

    @Test
    void entriesOf_whenASideOrACorporateActionIsAsked_keepTradesOfItAlone() {
        // Given
        trade(EMAIL, "bonus", self, JAN_1.plusDays(5), CorporateActionType.BONUS);

        // When / Then
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, null, null, null, null, TransactionType.BUY, null)))
                .containsExactly("trade", "bonus");
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, null, null, null, null, TransactionType.SELL, null))).isEmpty();
        assertThat(kept(made(true))).containsExactly("bonus");
        assertThat(kept(made(false))).containsExactly("trade", "movement", "transfer");
    }

    @Test
    void entriesOf_whenAnInstrumentKindIsAsked_keepTheStocksOfThatKindOnFile() {
        // Given
        InstrumentEntity trust = instruments.findById("OTHER").orElseThrow();
        trust.is(InstrumentKind.REIT);
        instruments.save(trust);

        // When / Then
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, null, null, InstrumentKind.REIT, null, null, null)))
                .containsExactly("movement");
    }

    @Test
    void newestFirst_whenIdsAreNamed_answersThoseLiveEntriesOfTheUserAlone() {
        // Given
        removeOneOfEachKind();
        List<String> ids = List.of("trade", "movement", "removed-movement", "transfer", "theirs", "unknown");

        // When / Then
        assertThat(ledger.newestFirst(EMAIL, ids, HoldingEntryFilter.everything(), PageRequest.of(0, 50)).getContent())
                .extracting(HoldingEntry::id).containsExactly("transfer", "movement", "trade");
        assertThat(ledger.newestFirst(EMAIL, ids, HoldingEntryFilter.ofHolder(Optional.of(mother)), PageRequest.of(0, 50)).getContent())
                .extracting(HoldingEntry::id).containsExactly("movement");
    }

    @Test
    void newestFirst_whenReadPageByPage_givesEachEntryOnceLatestEnteredFirstWithinADay() {
        // Given: on the allotment's day, two trades entered in turn and a move
        trade(EMAIL, "b-earlier", self, JAN_1.plusDays(1), null);
        trade(EMAIL, "a-later", self, JAN_1.plusDays(1), null);
        transfer("same-day-move", false, JAN_1.plusDays(1));

        // When
        List<Page<HoldingEntry>> pages = IntStream.range(0, 4)
                .mapToObj(page -> ledger.newestFirst(EMAIL, HoldingEntryFilter.everything(), PageRequest.of(page, 2))).toList();

        // Then
        assertThat(pages.stream().flatMap(page -> page.getContent().stream()).map(HoldingEntry::id))
                .containsExactly("transfer", "a-later", "b-earlier", "same-day-move", "movement", "trade");
        assertThat(pages.subList(0, 3)).extracting(Page::getTotalElements).containsOnly(6L);
        assertThat(pages.getLast().getContent()).isEmpty();
    }

    @Test
    void newestFirst_whenManyTradesAreOnFile_readsOnlyThoseThePageCanReach() {
        // Given
        IntStream.range(1, 6).forEach(day -> trade(EMAIL, "trade-" + day, self, JAN_1.plusDays(10 + day), null));
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        // When
        Page<HoldingEntry> first = ledger.newestFirst(EMAIL, HoldingEntryFilter.everything(), PageRequest.of(0, 2));

        // Then
        assertThat(first.getContent()).extracting(HoldingEntry::id).containsExactly("trade-5", "trade-4");
        assertThat(first.getTotalElements()).isEqualTo(8);
        assertThat(statistics.getEntityStatistics(TransactionEntity.class.getName()).getLoadCount()).isEqualTo(2);
    }

    @Test
    void summary_whenAHolderIsNamed_countsTheirEntriesAlone() {
        // When
        var mothers = analyticsService.getPortfolioSummary(UserMail.from(EMAIL), Optional.of(mother));
        var everyones = analyticsService.getPortfolioSummary(UserMail.from(EMAIL), Optional.empty());

        // Then
        assertThat(mothers.getTotalTrades()).isZero();
        assertThat(mothers.getMovementCredits()).isEqualTo(1);
        assertThat(everyones.getTotalTrades()).isEqualTo(1);
    }

    @Test
    void entriesOf_whenNarrowed_readNoRowTheyLeaveOut() {
        // Given
        trade(EMAIL, "later", self, JAN_1.plusDays(40), null);
        removeOneOfEachKind();
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        // When
        List<String> january = kept(HoldingEntryFilter.tradesOf(Optional.of(self), Optional.of(new DatePeriod(JAN_1, JAN_1.plusDays(30)))));

        // Then
        assertThat(january).containsExactly("trade");
        assertThat(statistics.getEntityStatistics(TransactionEntity.class.getName()).getLoadCount()).isOne();
        assertThat(statistics.getEntityStatistics(SecurityMovementEntity.class.getName()).getLoadCount()).isZero();
        assertThat(statistics.getEntityStatistics(CustodyTransferEntity.class.getName()).getLoadCount()).isZero();
    }

    private static HoldingEntryFilter at(BrokerName broker) {
        return new HoldingEntryFilter(null, broker, null, null, null, null, null, null, null, null);
    }

    private static HoldingEntryFilter between(LocalDate from, LocalDate to) {
        return new HoldingEntryFilter(null, null, null, null, from, to, null, null, null, null);
    }

    private static HoldingEntryFilter searching(String text) {
        return new HoldingEntryFilter(null, null, null, null, null, null, null, text, null, null);
    }

    private static HoldingEntryFilter made(boolean fromCorporateAction) {
        return new HoldingEntryFilter(null, null, null, null, null, null, null, null, null, fromCorporateAction);
    }

    private List<String> kept(HoldingEntryFilter filter) {
        return ledger.entriesOf(EMAIL, filter).stream().map(HoldingEntry::id).toList();
    }

    private List<String> removed(HoldingEntryFilter filter) {
        return ledger.removed(EMAIL, filter, PageRequest.of(0, 50)).getContent().stream().map(row -> row.entry().id()).toList();
    }

    private void removeOneOfEachKind() {
        TransactionEntity trade = trade(EMAIL, "removed-trade", self, JAN_1, null);
        trade.setVoidedAt(JAN_1.plusDays(50).atStartOfDay());
        transactionRepository.save(trade);
        movement("removed-movement", true);
        transfer("removed-transfer", true);
    }

    private TransactionEntity trade(String email, String id, String holderId, LocalDate day, CorporateActionType action) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail(email);
        trade.setAccountHolderId(holderId);
        trade.setStockCode("ACME");
        trade.setStockName("Acme Paints Ltd");
        trade.setAssetType(AssetType.EQUITY);
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setTransactionType(TransactionType.BUY);
        trade.setTransactionDate(day);
        trade.setQuantity(10.0);
        trade.setPrice(100.0);
        trade.setCorporateActionType(action);
        return saveTransaction(trade);
    }

    private void movement(String id, boolean removed) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId(id);
        movement.setEmail(EMAIL);
        movement.setAccountHolderId(mother);
        movement.setBrokerName(BrokerName.FYERS);
        movement.setAssetType(AssetType.EQUITY);
        movement.setStockCode("OTHER");
        movement.setIsin(isinFor("OTHER"));
        movement.setDirection(MovementDirection.CREDIT);
        movement.setReasonCode(MovementReasonCode.IPO_CREDIT);
        movement.setQuantity(1);
        movement.setMovementDate(JAN_1.plusDays(1));
        movement.setVoided(removed);
        movements.save(movement);
    }

    private void transfer(String id, boolean removed) {
        transfer(id, removed, JAN_1.plusDays(2));
    }

    private void transfer(String id, boolean removed, LocalDate day) {
        CustodyTransferEntity transfer = new CustodyTransferEntity();
        transfer.setId(id);
        transfer.setEmail(EMAIL);
        transfer.setAccountHolderId(self);
        transfer.setFromBroker(BrokerName.ZERODHA);
        transfer.setToBroker(BrokerName.UPSTOX);
        transfer.setAssetType(AssetType.EQUITY);
        transfer.setStockCode("ACME");
        transfer.setStockName("Acme Paints Ltd");
        transfer.setQuantity(1);
        transfer.setTransferDate(day);
        transfer.setVoided(removed);
        transfers.save(transfer);
    }
}
