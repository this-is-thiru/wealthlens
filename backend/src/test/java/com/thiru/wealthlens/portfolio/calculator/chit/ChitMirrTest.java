package com.thiru.wealthlens.portfolio.calculator.chit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.thiru.wealthlens.portfolio.calculator.chit.ChitMirr.Status;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.MirrAssumptions;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitXirr.Flow;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class ChitMirrTest {

    private static final LocalDate START = LocalDate.of(2027, 1, 1);
    private static final MirrAssumptions ASSUMPTIONS =
            new MirrAssumptions(new BigDecimal("0.08"), new BigDecimal("0.12"));

    @Test
    void calculate_whenTheCashFlowsAreOneYearApart_returnsTheGrowthRate() {
        // Given
        LocalDate end = START.plusDays(365);
        List<Flow> flows = List.of(flow(START, "-100"), flow(end, "110"));

        // When
        ChitMirr.Result result = ChitMirr.calculate(flows, ASSUMPTIONS, false);

        // Then
        assertThat(result.status()).isEqualTo(Status.AVAILABLE);
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(0.10, within(1e-12)));
        assertThat(result.startDate()).contains(START);
        assertThat(result.endDate()).contains(end);
    }

    @Test
    void calculate_whenThePayoutSharesAPaymentDate_appliesBothRatesToNettedFlows() {
        // Given
        LocalDate payoutDate = START.plusMonths(1);
        LocalDate end = START.plusMonths(2);
        List<Flow> flows = List.of(flow(end, "-100"), flow(payoutDate, "250"), flow(START, "-100"),
                flow(payoutDate, "-100"));

        // When
        ChitMirr.Result result = ChitMirr.calculate(flows, ASSUMPTIONS, false);

        // Then
        double presentPayments = 100 + 100 / Math.pow(1.08, 59.0 / 365);
        double terminalReceipts = 150 * Math.pow(1.12, 28.0 / 365);
        double expected = Math.pow(terminalReceipts / presentPayments, 365.0 / 59) - 1;
        assertThat(result.status()).isEqualTo(Status.AVAILABLE);
        assertThat(result.annualRate()).hasValueSatisfying(rate -> assertThat(rate).isCloseTo(expected, within(1e-12)));
    }

    @Test
    void calculate_whenReceiptsCancelOnTheSameDay_reportsInsufficientData() {
        // Given
        List<Flow> flows = List.of(flow(START, "100"), flow(START, "-100"), flow(START.plusMonths(1), "-50"));

        // When
        ChitMirr.Result result = ChitMirr.calculate(flows, ASSUMPTIONS, false);

        // Then
        assertThat(result.status()).isEqualTo(Status.INSUFFICIENT_DATA);
        assertThat(result.annualRate()).isEmpty();
    }

    @Test
    void calculate_whenAllFlowsArePayments_reportsInsufficientData() {
        // Given
        List<Flow> flows = List.of(flow(START, "-100"), flow(START.plusMonths(1), "-50"));

        // When
        ChitMirr.Result result = ChitMirr.calculate(flows, ASSUMPTIONS, false);

        // Then
        assertThat(result.status()).isEqualTo(Status.INSUFFICIENT_DATA);
        assertThat(result.annualRate()).isEmpty();
    }

    @Test
    void calculate_whenAnnualizationOverflows_reportsOutsideNumericalRange() {
        // Given
        List<Flow> flows = List.of(flow(START, "-1"), flow(START.plusDays(1), "100000000"));

        // When
        ChitMirr.Result result = ChitMirr.calculate(flows, ASSUMPTIONS, false);

        // Then
        assertThat(result.status()).isEqualTo(Status.OUTSIDE_NUMERICAL_RANGE);
        assertThat(result.annualRate()).isEmpty();
    }

    private static Flow flow(LocalDate date, String amount) {
        return new Flow(date, RupeeAmount.of(amount));
    }
}
