package com.thiru.wealthlens.portfolio.profitloss.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.CashFlow;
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
        double xirr = XirrCalculator.calculate(flows).orElseThrow();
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
        double xirr = XirrCalculator.calculate(flows).orElseThrow();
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

    /** 1,05,000 for 1,00,000 after 5 days: 1.05 to the power 365 / 5 = 73, less 1, is e^(73 x 0.0487902) - 1 = 34.22. */
    @Test
    void calculate_whenAShortGainIsAboveTenTimesAYear_givesItsRate() {
        assertThat(XirrCalculator.calculate(oneSale(105000.0, 5)).orElseThrow()).isCloseTo(34.22, within(0.01));
    }

    /** 90,000 for 1,00,000 after 7 days: 0.9 to the power 365 / 7 = 52.14, less 1, is e^(-52.14 x 0.1053605) - 1 = -0.9959. */
    @Test
    void calculate_whenAShortLossCanStillBeSaidByTheYear_givesItsRate() {
        assertThat(XirrCalculator.calculate(oneSale(90000.0, 7)).orElseThrow()).isCloseTo(-0.9959, within(0.0001));
    }

    /** Half lost in 10 days: 0.5 to the power 36.5, less 1, is -100% to eleven places; it was answered as +1,000% (W-871). */
    @Test
    void calculate_whenTheLossIsTooSteepToSayByTheYear_givesNoRate() {
        assertThat(XirrCalculator.calculate(oneSale(50000.0, 10))).isEmpty();
    }

    /** No time passes, so no yearly rate turns one sum into the other, nor is any one rate right for equal sums. */
    @Test
    void calculate_whenEveryFlowIsOnOneDay_givesNoRate() {
        assertThat(XirrCalculator.calculate(oneSale(101000.0, 0))).isEmpty();
        assertThat(XirrCalculator.calculate(oneSale(100000.0, 0))).isEmpty();
    }

    /** 36,000 for 1,00,000 after 730 days: the square root of 0.36 is 0.6, so -40%; its other root, -0.6, was answered as -160%. */
    @Test
    void calculate_whenMostIsLostOverTwoYears_givesTheRateAboveMinusOne() {
        assertThat(XirrCalculator.calculate(oneSale(36000.0, 730)).orElseThrow()).isCloseTo(-0.40, within(0.0001));
    }

    private static List<CashFlow> oneSale(double soldFor, int daysLater) {
        LocalDate bought = LocalDate.of(2025, 1, 1);
        return List.of(new CashFlow(-100000.0, bought), new CashFlow(soldFor, bought.plusDays(daysLater)));
    }
}
