package com.thiru.wealthlens.portfolio.charges.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.identity.privacy.HeldAccounts;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeCategory;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeRuleSource;
import com.thiru.wealthlens.portfolio.charges.dto.response.MaintenanceEstimate;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeEngine;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Annual maintenance, billed per demat account rather than per user.
 *
 * <p>Unlike every other charge in the system this one is not triggered by a trade: it is a cycle a
 * clock runs, over accounts rather than transactions. That is why it is a service of its own and not
 * another calculator.
 *
 * <p>The property that matters is that re-running a cycle is a no-op. Someone will run it twice —
 * a retried job, a reprocessed quarter — and a second charge would be indistinguishable from a
 * legitimate one.
 */
@ExtendWith(MockitoExtension.class)
class AmcChargeServiceTest {

    private static final LocalDate BILLED_THROUGH = LocalDate.of(2026, 3, 31);
    private static final String EMAIL = "investor@example.com";
    private static final String DEMAT = "1208160000000001";

    @Mock
    private ChargeAccountRepository chargeAccountRepository;

    @Mock
    private UserChargeService userChargeService;

    @Mock
    private HeldAccounts heldAccounts;

    @Mock
    private ChargeEngine chargeEngine;

    private AmcChargeService service;

    @BeforeEach
    void setUp() {
        service = new AmcChargeService(chargeAccountRepository, userChargeService,
                heldAccounts, chargeEngine, on(LocalDate.of(2024, 12, 1)));
    }

    private static Clock on(LocalDate day) {
        return Clock.fixed(day.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC);
    }

    @Test
    void nextFee_whenYearsAreUnbilled_givesTheFirstPeriodToEndFromToday() {
        // Given — opened on 1 April 2024, billed annually, never billed: years end on 31 March 2025, 2026 and 2027
        ChargeAccountEntity account = account(DEMAT, null);
        when(chargeEngine.compute(any())).thenReturn(ChargeComputation.empty(ChargeResolution.NO_SCHEDULE));

        // When / Then — the last day of a period still counts as in it
        assertThat(nextFeeOn(LocalDate.of(2026, 12, 26), account)).isEqualTo(LocalDate.of(2027, 3, 31));
        assertThat(nextFeeOn(LocalDate.of(2026, 3, 31), account)).isEqualTo(LocalDate.of(2026, 3, 31));
    }

    private LocalDate nextFeeOn(LocalDate today, ChargeAccountEntity account) {
        return new AmcChargeService(chargeAccountRepository, userChargeService, heldAccounts, chargeEngine, on(today)).nextFee(account)
                .orElseThrow().billedThrough();
    }

    @Test
    void nextFee_whenTheFirstCycleHasNoCard_reportsThePeriodWithoutInventingAnAmount() {
        // Given — opened on 1 April 2024 and billed annually
        ChargeAccountEntity account = account(DEMAT, null);
        when(chargeEngine.compute(any())).thenReturn(ChargeComputation.empty(ChargeResolution.NO_SCHEDULE));

        // When
        var estimate = service.nextFee(account).orElseThrow();

        // Then
        assertThat(estimate.billedThrough()).isEqualTo(LocalDate.of(2025, 3, 31));
        assertThat(estimate.amount()).isEmpty();
        assertThat(estimate.resolution()).isEqualTo(ChargeResolution.NO_SCHEDULE);
        account.setOpenedOn(null);
        assertThat(service.nextFee(account)).isEmpty();
        account.setOpenedOn(LocalDate.of(2024, 4, 1));
        account.setStatus(EntityStatus.INACTIVE);
        assertThat(service.nextFee(account)).isEmpty();
    }

    @Test
    void feeThrough_whenARunWouldBillOrSkipTheAccount_saysWhatItWouldChargeOrWhyNot() {
        // Given — ₹300 for the period, then no card on file
        ChargeAccountEntity account = account(DEMAT, null);
        when(chargeEngine.compute(any())).thenReturn(new ChargeComputation(
                "sched-1", "ZERODHA_AMC", null, null, null, ChargeResolution.RESOLVED, List.of(), 300.0))
                .thenReturn(ChargeComputation.empty(ChargeResolution.NO_SCHEDULE));

        // When
        MaintenanceEstimate billed = service.feeThrough(account, BILLED_THROUGH);
        MaintenanceEstimate skipped = service.feeThrough(account, BILLED_THROUGH);

        // Then
        assertThat(billed).isEqualTo(new MaintenanceEstimate(BILLED_THROUGH, ChargeResolution.RESOLVED, Optional.of(300.0)));
        assertThat(skipped).isEqualTo(new MaintenanceEstimate(BILLED_THROUGH, ChargeResolution.NO_SCHEDULE, Optional.empty()));
        assertThat(account.getLastBilledThrough()).isNull();
        verify(userChargeService, never()).computeAndRecord(any());
    }

    @Test
    void runCycle_billsEveryAccountThatIsDue() {
        // Given
        givenDue(account(DEMAT, null), account("1208160000000002", null));
        givenCharged(300.0);

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        verify(userChargeService, times(2)).computeAndRecord(any());
    }

    @Test
    void runCycle_whenTheAccountIsHeldForErasure_billsNothing() {
        // Given — W-237d C3a: a request to erase the account stops processing at once
        givenDue(account(DEMAT, null));
        when(heldAccounts.contains(EMAIL)).thenReturn(true);

        // When
        List<ChargeAccountEntity> billed = service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        assertThat(billed).isEmpty();
        verify(userChargeService, never()).computeAndRecord(any());
    }

    @Test
    void findDue_whenTheAccountIsHeldForErasure_leavesItOut() {
        // Given
        when(chargeAccountRepository.findDueForAmc(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH))
                .thenReturn(List.of(account(DEMAT, null)));
        when(heldAccounts.contains(EMAIL)).thenReturn(true);

        // When / Then
        assertThat(service.findDue(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH)).isEmpty();
    }

    @Test
    void runCycle_pricesTheAccountAsAnAmcCycleRatherThanATrade() {
        // Given — no scrip, no quantity, no turnover. A rate card scoped to an asset type cannot
        // apply to it, which is why the AMC card must leave that dimension unset.
        givenDue(account(DEMAT, null));
        givenCharged(300.0);

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        ChargeContext context = capturePriced();
        assertThat(context.event()).isEqualTo(ChargeEvent.AMC_CYCLE);
        assertThat(context.email()).isEqualTo(EMAIL);
        assertThat(context.accountHolderId()).isEqualTo("self");
        assertThat(context.brokerName()).isEqualTo(BrokerName.ZERODHA);
        assertThat(context.transactionDate()).isEqualTo(BILLED_THROUGH);
        assertThat(context.stockCode()).isNull();
        assertThat(context.assetType()).isNull();
    }

    @Test
    void runCycle_whenTheAccountIsQuarterly_publishesItsOpeningDateAgeAndBillingsAYear() {
        // Given — opened 2025-04-01 and billed through 2026-03-31, the last day of its first year
        ChargeAccountEntity account = account(DEMAT, null);
        account.setOpenedOn(LocalDate.of(2025, 4, 1));
        account.setAmcFrequency(AmcChargeFrequency.QUARTERLY);
        when(chargeAccountRepository.findDueForAmcLocked(AmcChargeFrequency.QUARTERLY, BILLED_THROUGH)).thenReturn(List.of(account));
        givenCharged(75.0);

        // When
        service.runCycle(AmcChargeFrequency.QUARTERLY, BILLED_THROUGH);

        // Then
        assertThat(capturePriced().attributes()).isEqualTo(
                Map.of("accountOpenedOn", "2025-04-01", "accountCompletedYears", 0L, "billingsPerYear", 4));
    }

    @Test
    void runCycle_whenBilledThroughTheFirstAnniversary_publishesOneCompletedYear() {
        // Given
        ChargeAccountEntity account = account(DEMAT, null);
        account.setOpenedOn(LocalDate.of(2025, 3, 31));
        givenDue(account);
        givenCharged(300.0);

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        assertThat(capturePriced().attributes()).containsEntry("accountCompletedYears", 1L);
    }

    @Test
    void runCycle_whenTheAccountHasNoOpeningDate_publishesOnlyTheBillingsAYear() {
        // Given
        ChargeAccountEntity account = account(DEMAT, null);
        account.setOpenedOn(null);
        givenDue(account);
        givenCharged(300.0);

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        assertThat(capturePriced().attributes()).isEqualTo(Map.of("billingsPerYear", 1));
    }

    @Test
    void runCycle_keysTheChargeOnTheAccountAndThePeriod() {
        // Given — user charges are keyed on transaction id, so a stable synthetic id is what makes
        // a re-run rewrite the same row instead of appending a second charge
        givenDue(account(DEMAT, null));
        givenCharged(300.0);

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        assertThat(capturePriced().transactionId()).isEqualTo("AMC-" + DEMAT + "-" + BILLED_THROUGH);
    }

    @Test
    void runCycle_advancesTheAccountsBillingWatermark() {
        // Given
        givenDue(account(DEMAT, null));
        givenCharged(300.0);

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        assertThat(captureSaved().getLastBilledThrough()).isEqualTo(BILLED_THROUGH);
    }

    @Test
    void runCycle_recordsWhatWasBilledAndForWhichPeriod() {
        // Given — billed once before, through the end of the previous year
        givenDue(account(DEMAT, LocalDate.of(2025, 3, 31)));
        givenCharged(300.0);

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then — the new period starts the day after the last one ended, leaving no gap and no overlap
        ChargeAccountEntity.BillingEvent event = captureSaved().getBillingEvents().getLast();
        assertThat(event.getPeriodFrom()).isEqualTo(LocalDate.of(2025, 4, 1));
        assertThat(event.getPeriodTo()).isEqualTo(BILLED_THROUGH);
        assertThat(event.getChargedOn()).isEqualTo(BILLED_THROUGH);
        assertThat(event.getUserChargeId()).isEqualTo("row-1");
        assertMoney(300.0, event.getAmount());
    }

    @Test
    void runCycle_whenTheAccountHasNeverBeenBilled_chargesFromWhenItWasOpened() {
        // Given
        givenDue(account(DEMAT, null));
        givenCharged(300.0);

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        assertThat(captureSaved().getBillingEvents().getLast().getPeriodFrom())
                .isEqualTo(LocalDate.of(2024, 4, 1));
    }

    @Test
    void runCycle_whenAnAccountIsAlreadyBilledThroughThatDate_skipsIt() {
        // Given — the repository query excludes these, but the guard is restated here because a
        // second charge is indistinguishable from a legitimate one once written
        givenDue(account(DEMAT, BILLED_THROUGH));

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        verify(userChargeService, never()).computeAndRecord(any());
        verify(chargeAccountRepository, never()).save(any());
    }

    @Test
    void runCycle_whenAnAccountIsBilledBeyondThatDate_skipsIt() {
        // Given — a cycle re-run for an earlier period than the account has reached
        givenDue(account(DEMAT, LocalDate.of(2027, 3, 31)));

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        verify(userChargeService, never()).computeAndRecord(any());
    }

    @Test
    void runCycle_whenNoRateCardCoversTheCycle_leavesTheWatermarkWhereItWas() {
        // Given — charging nothing because no card was on file is a gap, not a free account. Moving
        // the watermark would mean the period is never billed once the card is added.
        givenDue(account(DEMAT, null));
        when(userChargeService.computeAndRecord(any()))
                .thenReturn(ChargeComputation.empty(ChargeResolution.NO_SCHEDULE));

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        verify(chargeAccountRepository, never()).save(any());
    }

    @Test
    void runCycle_whenTheCardResolvesToNoCharge_stillAdvancesTheWatermark() {
        // Given — a broker that genuinely levies no maintenance charge. This is a real rate, and the
        // period is settled, so it must not be retried every cycle.
        givenDue(account(DEMAT, null));
        when(userChargeService.computeAndRecord(any()))
                .thenReturn(new ChargeComputation("sched-1", "ZERODHA_AMC", null, null, null,
                        ChargeResolution.RESOLVED, List.of(), 0.0));
        when(userChargeService.findForTransaction(anyString(), anyString())).thenReturn(row("row-1"));
        when(chargeAccountRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        // When
        service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        assertThat(captureSaved().getLastBilledThrough()).isEqualTo(BILLED_THROUGH);
    }

    @Test
    void runCycle_returnsWhatItBilled() {
        // Given
        givenDue(account(DEMAT, null), account("1208160000000002", BILLED_THROUGH));
        givenCharged(300.0);

        // When / Then — the account already billed is not counted
        assertThat(service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH)).hasSize(1);
    }

    @Test
    void runCycle_whenNothingIsDue_doesNothing() {
        // Given
        when(chargeAccountRepository.findDueForAmcLocked(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH))
                .thenReturn(List.of());

        // When / Then
        assertThat(service.runCycle(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH)).isEmpty();
    }

    // ---------------------------------------------------------------- fixtures

    private void givenDue(ChargeAccountEntity... accounts) {
        when(chargeAccountRepository.findDueForAmcLocked(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH))
                .thenReturn(List.of(accounts));
    }

    private void givenCharged(double amount) {
        ChargeLine line = new ChargeLine();
        line.setCode("AMC");
        line.setCategory(ChargeCategory.SUBSCRIPTION);
        line.setBasis(ChargeBasis.FLAT);
        line.setSource(ChargeRuleSource.SCHEDULE);
        line.setAmount(amount);

        when(userChargeService.computeAndRecord(any())).thenReturn(new ChargeComputation(
                "sched-1", "ZERODHA_AMC", null, null, null, ChargeResolution.RESOLVED, List.of(line), amount));
        when(userChargeService.findForTransaction(anyString(), anyString())).thenReturn(row("row-1"));
        when(chargeAccountRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private ChargeContext capturePriced() {
        ArgumentCaptor<ChargeContext> captor = ArgumentCaptor.forClass(ChargeContext.class);
        verify(userChargeService).computeAndRecord(captor.capture());
        return captor.getValue();
    }

    private ChargeAccountEntity captureSaved() {
        ArgumentCaptor<ChargeAccountEntity> captor = ArgumentCaptor.forClass(ChargeAccountEntity.class);
        verify(chargeAccountRepository).save(captor.capture());
        return captor.getValue();
    }

    private static UserChargeEntity row(String id) {
        UserChargeEntity row = new UserChargeEntity();
        row.setId(id);
        return row;
    }

    private static ChargeAccountEntity account(String dematAccountId, LocalDate lastBilledThrough) {
        ChargeAccountEntity account = new ChargeAccountEntity();
        account.setEmail(EMAIL);
        account.setAccountHolderId("self");
        account.setBrokerName(BrokerName.ZERODHA);
        account.setDematAccountId(dematAccountId);
        account.setOpenedOn(LocalDate.of(2024, 4, 1));
        account.setAmcFrequency(AmcChargeFrequency.ANNUALLY);
        account.setLastBilledThrough(lastBilledThrough);
        account.setBillingEvents(new ArrayList<>());
        account.setStatus(EntityStatus.ACTIVE);
        return account;
    }


    // ========================================
    // What is due — the alternative to a scheduler
    // ========================================

    /**
     * Nothing schedules the AMC cycle: it runs when a human calls it. That is a deliberate choice,
     * and it makes silent non-billing the failure mode — six months could pass with nobody billed and
     * nothing anywhere saying so. This is the query that makes the gap visible, and it is a read: it
     * reports what {@code runCycle} would bill without billing it.
     */
    @Test
    void findDue_reportsTheAccountsACycleWouldBillWithoutBillingThem() {
        // Given
        ChargeAccountEntity due = account(DEMAT, LocalDate.of(2025, 3, 31));
        when(chargeAccountRepository.findDueForAmc(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH))
                .thenReturn(List.of(due));

        // When
        List<ChargeAccountEntity> result = service.findDue(AmcChargeFrequency.ANNUALLY, BILLED_THROUGH);

        // Then
        assertThat(result).containsExactly(due);
        verifyNoInteractions(userChargeService);
    }

    @Test
    void findDue_whenNothingIsDue_isEmpty() {
        // Given
        when(chargeAccountRepository.findDueForAmc(any(), any())).thenReturn(List.of());

        // When / Then
        assertThat(service.findDue(AmcChargeFrequency.QUARTERLY, BILLED_THROUGH)).isEmpty();
        verifyNoInteractions(userChargeService);
    }

}
