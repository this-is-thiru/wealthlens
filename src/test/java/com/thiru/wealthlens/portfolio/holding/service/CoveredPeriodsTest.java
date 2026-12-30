package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimelineAnswer;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimelineAnswer.BlockingGap;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimelineAnswer.HeldSale;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CoveredPeriodEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods.BrokerHolder;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Source;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/** Unit tests for {@link CoveredPeriods#timeline} (W-586g g1, D-1468). */
@ExtendWith(MockitoExtension.class)
class CoveredPeriodsTest {

    private static final String EMAIL = "timeline@example.com";
    private static final String HOLDER = "holder-1";
    private static final String OTHER_HOLDER = "holder-2";

    @Mock
    private CoveredPeriodRepository coveredPeriodRepository;

    @Mock
    private AccountHolders accountHolders;

    @Mock
    private PendingTradeRepository pendingTradeRepository;

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private ApplicationEventPublisher events;

    private CoveredPeriods coveredPeriods;

    @BeforeEach
    void setUp() {
        coveredPeriods = new CoveredPeriods(coveredPeriodRepository, accountHolders, pendingTradeRepository, instrumentService, events);
        AccountHolderEntity holderEntity = new AccountHolderEntity();
        holderEntity.setId(HOLDER);
        lenient().when(accountHolders.resolve(EMAIL, Optional.of(HOLDER))).thenReturn(holderEntity);
    }

    @Test
    void timeline_whenTwoBlockingGapsExist_assignsSaleToLatestBlockingGapBeforeItOnly() {
        // Given: three stated periods leaving two blocking gaps: 2018-04-01..2019-03-31 and 2020-04-01..2021-03-31
        when(coveredPeriodRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(
                        period("2017-04-01", "2018-03-31", Source.STATED),
                        period("2019-04-01", "2020-03-31", Source.STATED),
                        period("2021-04-01", "2022-03-31", Source.STATED)));
        when(pendingTradeRepository.findByEmailAndStatusAndReasonCodeInTradeOrder(
                EMAIL, PendingTradeStatus.PENDING, PendingReasonCode.EXCEEDS_HOLDING))
                .thenReturn(List.of(
                        heldSale("p1", "INFY", "2021-06-10", 10.0, HOLDER),
                        heldSale("p2", "TCS", "2021-07-12", 5.0, HOLDER),
                        heldSale("p3", "WIPRO", "2021-08-01", 3.0, OTHER_HOLDER)));
        // One stock has a name on file, the other none
        when(instrumentService.namesOf(Set.of("INFY", "TCS", "WIPRO"))).thenReturn(Map.of("INFY", "Infosys Limited"));

        // When
        CoverageTimelineAnswer answer = coveredPeriods.timeline(EMAIL, BrokerName.ZERODHA, Optional.of(HOLDER));

        // Then: first blocking gap has no sales; second has INFY then TCS; other holder excluded
        assertThat(answer.blockingGaps()).containsExactly(
                new BlockingGap(LocalDate.parse("2018-04-01"), LocalDate.parse("2019-03-31"), List.of()),
                new BlockingGap(LocalDate.parse("2020-04-01"), LocalDate.parse("2021-03-31"), List.of(
                        new HeldSale("p1", "INFY", LocalDate.parse("2021-06-10"), 10.0, "Infosys Limited"),
                        new HeldSale("p2", "TCS", LocalDate.parse("2021-07-12"), 5.0, null))));
    }

    @Test
    void timeline_whenRowsPeriodLeavesAGap_includesItInGapsButNotInBlockingGaps() {
        when(coveredPeriodRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(
                        period("2019-04-01", "2020-03-31", Source.STATED),
                        period("2021-04-01", "2022-03-31", Source.STATED),
                        period("2022-06-05", "2022-06-20", Source.ROWS)));
        when(pendingTradeRepository.findByEmailAndStatusAndReasonCodeInTradeOrder(
                EMAIL, PendingTradeStatus.PENDING, PendingReasonCode.EXCEEDS_HOLDING))
                .thenReturn(List.of());

        CoverageTimelineAnswer answer = coveredPeriods.timeline(EMAIL, BrokerName.ZERODHA, Optional.of(HOLDER));

        assertThat(answer.gaps()).hasSize(2);
        assertThat(answer.blockingGaps()).hasSize(1);
        assertThat(answer.blockingGaps().getFirst().coversFrom()).isEqualTo(LocalDate.parse("2020-04-01"));
        assertThat(answer.blockingGaps().getFirst().coversTo()).isEqualTo(LocalDate.parse("2021-03-31"));
    }

    @Test
    void blockingGaps_whenTwoHoldersHaveFiles_keepsEachOnesOwn() {
        // Given: one holder's files leave March out; the other's leave none, though the two together would cover March
        CoveredPeriodEntity theirs = period("2024-01-01", "2024-12-31", Source.STATED);
        theirs.setAccountHolderId(OTHER_HOLDER);
        when(coveredPeriodRepository.findByEmail(EMAIL)).thenReturn(List.of(period("2024-01-01", "2024-02-29", Source.STATED), theirs,
                period("2024-04-01", "2024-12-31", Source.STATED)));

        // When
        Map<BrokerHolder, List<Range>> gaps = coveredPeriods.blockingGaps(EMAIL);

        // Then
        assertThat(gaps).containsExactlyInAnyOrderEntriesOf(Map.of(
                new BrokerHolder(BrokerName.ZERODHA, HOLDER), List.of(new Range(LocalDate.parse("2024-03-01"), LocalDate.parse("2024-03-31"))),
                new BrokerHolder(BrokerName.ZERODHA, OTHER_HOLDER), List.of()));
    }

    private static CoveredPeriodEntity period(String from, String to, Source source) {
        CoveredPeriodEntity entity = new CoveredPeriodEntity();
        entity.setEmail(EMAIL);
        entity.setBrokerName(BrokerName.ZERODHA);
        entity.setAccountHolderId(HOLDER);
        entity.setCoversFrom(LocalDate.parse(from));
        entity.setCoversTo(LocalDate.parse(to));
        entity.setPeriodSource(source);
        return entity;
    }

    private static PendingTradeEntity heldSale(String id, String stock, String date, double qty, String holderId) {
        PendingTradeEntity entity = new PendingTradeEntity();
        entity.setId(id);
        entity.setEmail(EMAIL);
        entity.setBrokerName(BrokerName.ZERODHA);
        entity.setAccountHolderId(holderId);
        entity.setStockCode(stock);
        entity.setTransactionDate(LocalDate.parse(date));
        entity.setQuantity(qty);
        entity.setStatus(PendingTradeStatus.PENDING);
        entity.setReasonCode(PendingReasonCode.EXCEEDS_HOLDING);
        return entity;
    }
}
