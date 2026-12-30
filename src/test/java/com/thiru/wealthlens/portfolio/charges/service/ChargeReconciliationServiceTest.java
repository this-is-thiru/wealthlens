package com.thiru.wealthlens.portfolio.charges.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.enums.NotComparedReason;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ReconciliationRowKind;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeReconciliationResponse;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

/**
 * The report Phase B exists to produce: what the engine computed against what the user typed.
 *
 * <p>Its whole value is that a reader can act on a delta, so the cases that matter most are the
 * ones where a naive implementation would report a delta that is not real — a trade whose entered
 * figure is unknown, and a computation that resolved nothing. Both are called out rather than
 * subtracted, because a shadow row reading "computed 0, entered 120, delta -120" is
 * indistinguishable from a genuine overcharge unless the report says the card was missing.
 */
@ExtendWith(MockitoExtension.class)
class ChargeReconciliationServiceTest {

    private static final String EMAIL = "recon@wealthlens.test";

    @Mock
    private UserChargeRepository userChargeRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private InstrumentService instrumentService;

    @InjectMocks
    private ChargeReconciliationService chargeReconciliationService;

    private static UserChargeEntity computed(String transactionId, double total, ChargeResolution resolution) {
        UserChargeEntity charge = new UserChargeEntity();
        charge.setEmail(EMAIL);
        charge.setTransactionId(transactionId);
        charge.setStockCode("RELIANCE");
        charge.setBrokerName(BrokerName.ZERODHA);
        charge.setAssetType(AssetType.EQUITY);
        charge.setEvent(ChargeEvent.BUY);
        charge.setTransactionDate(LocalDate.of(2025, 6, 10));
        charge.setTotalCharges(total);
        charge.setResolution(resolution);
        charge.setScheduleCode("ZERODHA_EQ_DELIVERY_2025_04");
        return charge;
    }

    private static TransactionEntity entered(String transactionId, double brokerCharges) {
        TransactionEntity transaction = new TransactionEntity();
        transaction.setId(transactionId);
        transaction.setEmail(EMAIL);
        transaction.setBrokerCharges(brokerCharges);
        return transaction;
    }

    @Test
    void enteredCharges_whenAChargeWasTyped_isThatChargeAndOtherwiseEmpty() {
        // Given -- one trade typed at 20, one stored nil as nothing was typed, one of another user, one gone
        TransactionEntity others = entered("txn-3", 50.00);
        others.setEmail("other@wealthlens.test");
        when(transactionRepository.findById("txn-1")).thenReturn(Optional.of(entered("txn-1", 20.00)));
        when(transactionRepository.findById("txn-2")).thenReturn(Optional.of(entered("txn-2", 0)));
        when(transactionRepository.findById("txn-3")).thenReturn(Optional.of(others));
        when(transactionRepository.findById("txn-4")).thenReturn(Optional.empty());

        // When / Then
        assertMoney(20.00, chargeReconciliationService.enteredCharges(EMAIL, "txn-1").orElseThrow());
        assertThat(chargeReconciliationService.enteredCharges(EMAIL, "txn-2")).isEmpty();
        assertThat(chargeReconciliationService.enteredCharges(EMAIL, "txn-3")).isEmpty();
        assertThat(chargeReconciliationService.enteredCharges(EMAIL, "txn-4")).isEmpty();
    }

    @Test
    void reconcile_whenBothFiguresArePresent_reportsTheDelta() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL))
                .thenReturn(List.of(computed("txn-1", 23.45, ChargeResolution.RESOLVED)));
        when(transactionRepository.findByEmail(EMAIL)).thenReturn(List.of(entered("txn-1", 20.00)));

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then
        assertThat(response.rows()).hasSize(1);
        ChargeReconciliationResponse.Row row = response.rows().getFirst();
        assertThat(row.transactionId()).isEqualTo("txn-1");
        assertThat(row.computed()).isEqualTo(23.45);
        assertThat(row.entered()).isEqualTo(20.00);
        assertThat(row.delta()).isEqualTo(3.45);
        assertThat(row.comparable()).isTrue();
    }

    /**
     * Floating-point subtraction of two two-decimal figures is not itself two decimals. A report
     * whose deltas read 3.4499999999999993 invites the reader to distrust the whole column.
     */
    @Test
    void reconcile_roundsTheDeltaToPaise() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL))
                .thenReturn(List.of(computed("txn-1", 119.67, ChargeResolution.RESOLVED)));
        when(transactionRepository.findByEmail(EMAIL)).thenReturn(List.of(entered("txn-1", 119.20)));

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then
        assertThat(response.rows().getFirst().delta()).isEqualTo(0.47);
        assertThat(response.totalDelta()).isEqualTo(0.47);
    }

    @Test
    void reconcile_sumsEachColumnAcrossRows() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL))
                .thenReturn(List.of(
                        computed("txn-1", 23.45, ChargeResolution.RESOLVED),
                        computed("txn-2", 10.10, ChargeResolution.RESOLVED)));
        when(transactionRepository.findByEmail(EMAIL))
                .thenReturn(List.of(entered("txn-1", 20.00), entered("txn-2", 12.00)));

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then
        assertThat(response.totalComputed()).isEqualTo(33.55);
        assertThat(response.totalEntered()).isEqualTo(32.00);
        assertThat(response.totalDelta()).isEqualTo(1.55);
        assertThat(response.comparableCount()).isEqualTo(2);
    }

    /**
     * A shadow row whose transaction is gone has no entered figure. Reporting it as zero would show
     * the engine's whole total as an overcharge.
     */
    @Test
    void reconcile_whenTheTransactionIsMissing_marksTheRowNotComparable() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL))
                .thenReturn(List.of(computed("txn-gone", 23.45, ChargeResolution.RESOLVED)));
        when(transactionRepository.findByEmail(EMAIL)).thenReturn(List.of());

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then
        ChargeReconciliationResponse.Row row = response.rows().getFirst();
        assertThat(row.comparable()).isFalse();
        assertThat(row.entered()).isNull();
        assertThat(row.delta()).isNull();
        assertThat(row.note()).contains("no transaction");
        assertThat(row.notComparedReason()).isEqualTo(NotComparedReason.TRADE_NOT_ON_FILE);
        assertThat(response.comparableCount()).isZero();
        assertThat(response.totalDelta()).isZero();
    }

    /**
     * A computation that resolved nothing is a zero for a reason. It is excluded from the totals and
     * said so, rather than counted as the engine undercharging by the entered amount.
     */
    @Test
    void reconcile_whenNothingResolved_marksTheRowNotComparable() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL))
                .thenReturn(List.of(computed("txn-1", 0.0, ChargeResolution.NO_SCHEDULE)));
        when(transactionRepository.findByEmail(EMAIL)).thenReturn(List.of(entered("txn-1", 20.00)));

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then
        ChargeReconciliationResponse.Row row = response.rows().getFirst();
        assertThat(row.comparable()).isFalse();
        assertThat(row.delta()).isNull();
        assertThat(row.note()).contains("NO_SCHEDULE");
        assertThat(row.notComparedReason()).isEqualTo(NotComparedReason.CHARGES_NOT_WORKED_OUT);
        assertThat(response.unresolvedCount()).isEqualTo(1);
        assertThat(response.totalDelta()).isZero();
    }

    /** By hand: 23.45 against 20.00 differs by 3.45; the second trade is priced at 12.00 and its file brought no charge (W-872). */
    @Test
    void reconcile_whenNoChargeWasEntered_leavesTheTradeOutOfTheTotalsAndCountsIt() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL)).thenReturn(List.of(
                computed("typed", 23.45, ChargeResolution.RESOLVED), computed("imported", 12.00, ChargeResolution.RESOLVED)));
        when(transactionRepository.findByEmail(EMAIL)).thenReturn(List.of(entered("typed", 20.00), entered("imported", 0)));

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then
        ChargeReconciliationResponse.Row imported = response.rows().get(1);
        assertThat(imported.entered()).isNull();
        assertThat(imported.delta()).isNull();
        assertThat(imported.comparable()).isFalse();
        assertThat(imported.note()).isEqualTo("not compared: no charge was entered for this trade");
        assertThat(imported.notComparedReason()).isEqualTo(NotComparedReason.NO_CHARGE_ENTERED);
        assertThat(response.rows().getFirst().notComparedReason()).isNull();
        assertMoney(23.45, response.totalComputed());
        assertMoney(20.00, response.totalEntered());
        assertMoney(3.45, response.totalDelta());
        assertThat(response.comparableCount()).isEqualTo(1);
        assertThat(response.notEnteredCount()).isEqualTo(1);
        assertThat(idsOf(Optional.of(ReconciliationRowKind.DIFFERENT), PageRequest.of(0, 5))).containsExactly("typed");
    }

    /** A trade is counted once: one with no rate card and no charge is unresolved, and one that is gone is neither. */
    @Test
    void reconcile_whenATradeWithNoChargeIsUnresolvedOrGone_doesNotCountItAsNotEntered() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL)).thenReturn(List.of(
                computed("no-card", 0.0, ChargeResolution.NO_SCHEDULE), computed("gone", 12.00, ChargeResolution.RESOLVED)));
        when(transactionRepository.findByEmail(EMAIL)).thenReturn(List.of(entered("no-card", 0)));

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then
        assertThat(response.notEnteredCount()).isZero();
        assertThat(response.unresolvedCount()).isEqualTo(1);
        assertThat(response.rows().getFirst().entered()).isNull();
        assertThat(response.rows().getFirst().note()).contains("NO_SCHEDULE");
    }

    @Test
    void reconcile_whenTheStockIsNamedOnFile_namesItInTheRow() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL))
                .thenReturn(List.of(computed("txn-1", 23.45, ChargeResolution.RESOLVED)));
        when(transactionRepository.findByEmail(EMAIL)).thenReturn(List.of(entered("txn-1", 20.00)));
        when(instrumentService.labelsOf(Set.of("RELIANCE")))
                .thenReturn(Map.of("RELIANCE", new InstrumentLabel("Reliance Industries Ltd", InstrumentKind.COMPANY_SHARE)));

        // When / Then
        assertThat(chargeReconciliationService.reconcile(EMAIL).rows().getFirst().stockName()).isEqualTo("Reliance Industries Ltd");
    }

    @Test
    void reconcile_countsTransactionsTheEngineNeverSaw() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL))
                .thenReturn(List.of(computed("txn-1", 23.45, ChargeResolution.RESOLVED)));
        when(transactionRepository.findByEmail(EMAIL))
                .thenReturn(List.of(entered("txn-1", 20.00), entered("txn-2", 15.00), entered("txn-3", 18.00)));

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then -- two of the three, deliberately not one: with a single reconciled row and a single
        // unseen one, counting the wrong side of the filter gives the same answer.
        assertThat(response.transactionsWithoutComputation()).isEqualTo(2);
    }

    @Test
    void reconcile_whenNothingWasRecorded_returnsAnEmptyReportRatherThanFailing() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL)).thenReturn(List.of());
        when(transactionRepository.findByEmail(EMAIL)).thenReturn(List.of());

        // When
        ChargeReconciliationResponse response = chargeReconciliationService.reconcile(EMAIL);

        // Then
        assertThat(response.rows()).isEmpty();
        assertThat(response.totalComputed()).isZero();
        assertThat(response.totalEntered()).isZero();
        assertThat(response.totalDelta()).isZero();
        assertThat(response.comparableCount()).isZero();
    }

    /** Three trades by hand: 23.45 against 20.00 differs by 3.45, 12.00 against 12.00 by nothing, and one has no rate card. */
    @Test
    void rows_whenAKindIsAsked_pagesOverThatKindAlone() {
        // Given
        when(userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL)).thenReturn(List.of(
                computed("differs", 23.45, ChargeResolution.RESOLVED), computed("same", 12.00, ChargeResolution.RESOLVED),
                computed("no-card", 0.0, ChargeResolution.NO_SCHEDULE)));
        when(transactionRepository.findByEmail(EMAIL))
                .thenReturn(List.of(entered("differs", 20.00), entered("same", 12.00), entered("no-card", 15.00)));

        // When / Then
        assertThat(idsOf(Optional.empty(), PageRequest.of(0, 2))).containsExactly("differs", "same");
        assertThat(idsOf(Optional.empty(), PageRequest.of(1, 2))).containsExactly("no-card");
        assertThat(idsOf(Optional.empty(), PageRequest.of(5, 2))).isEmpty();
        assertThat(idsOf(Optional.of(ReconciliationRowKind.DIFFERENT), PageRequest.of(0, 2))).containsExactly("differs");
        assertThat(idsOf(Optional.of(ReconciliationRowKind.UNRESOLVED), PageRequest.of(0, 2))).containsExactly("no-card");
        assertThat(chargeReconciliationService.rows(EMAIL, Optional.empty(), PageRequest.of(1, 2)).getTotalElements()).isEqualTo(3);
    }

    private List<String> idsOf(Optional<ReconciliationRowKind> only, PageRequest page) {
        return chargeReconciliationService.rows(EMAIL, only, page).map(ChargeReconciliationResponse.Row::transactionId).getContent();
    }
}
