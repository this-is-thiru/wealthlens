package com.thiru.wealthlens.util.calculator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.CashFlow;
import com.thiru.wealthlens.shared.util.calculator.XirrCalculator;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class XirrCalculatorTest {

    @Test
    void shouldMatchExpectedXirrForKnownCashFlows() {
        // Known case: -1000 on 2023-01-01, +1200 on 2024-01-01
        // Expected XIRR ≈ 20%
        List<CashFlow> flows = List.of(
            new CashFlow(-1000.0, LocalDate.of(2023, 1, 1)),
            new CashFlow(1200.0, LocalDate.of(2024, 1, 1))
        );
        double xirr = XirrCalculator.calculate(flows);
        assertThat(xirr).isCloseTo(0.20, within(0.01));
    }

    @Test
    void shouldHandleMultipleCashFlows() {
        // SIP-like scenario
        List<CashFlow> flows = List.of(
            new CashFlow(-1000.0, LocalDate.of(2023, 1, 1)),
            new CashFlow(-1000.0, LocalDate.of(2023, 2, 1)),
            new CashFlow(-1000.0, LocalDate.of(2023, 3, 1)),
            new CashFlow(3500.0, LocalDate.of(2023, 4, 1))
        );
        double xirr = XirrCalculator.calculate(flows);
        assertTrue(xirr > 0);
    }

    @Test
    void shouldThrowForSingleCashFlow() {
        List<CashFlow> flows = List.of(
            new CashFlow(-1000.0, LocalDate.of(2023, 1, 1))
        );
        assertThrows(IllegalArgumentException.class, () -> XirrCalculator.calculate(flows));
    }

    @Test
    void shouldThrowForAllSameSign() {
        List<CashFlow> flows = List.of(
            new CashFlow(-1000.0, LocalDate.of(2023, 1, 1)),
            new CashFlow(-500.0, LocalDate.of(2023, 2, 1))
        );
        assertThrows(IllegalArgumentException.class, () -> XirrCalculator.calculate(flows));
    }

    @Test
    void shouldHandlePositiveOnlyCashFlows() {
        List<CashFlow> flows = List.of(
            new CashFlow(1000.0, LocalDate.of(2023, 1, 1)),
            new CashFlow(500.0, LocalDate.of(2023, 2, 1))
        );
        assertThrows(IllegalArgumentException.class, () -> XirrCalculator.calculate(flows));
    }

    @Test
    void annualizedReturn_shouldReturnZeroForInvalidInputs() {
        assertThat(XirrCalculator.annualizedReturn(1000.0, 0.0, 365.0)).isEqualTo(0.0);
        assertThat(XirrCalculator.annualizedReturn(1000.0, -100.0, 365.0)).isEqualTo(0.0);
        assertThat(XirrCalculator.annualizedReturn(1000.0, 1000.0, 0.0)).isEqualTo(0.0);
    }

    @Test
    void annualizedReturn_shouldCalculateCorrectly() {
        // 1000 invested, 1100 returned in 365 days = 10% return
        double result = XirrCalculator.annualizedReturn(1100.0, 1000.0, 365.0);
        assertThat(result).isCloseTo(0.10, within(0.001));
    }
}
