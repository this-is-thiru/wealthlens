package com.thiru.wealthlens.portfolio.calculator.chit;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Credit;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Deferred;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Difference;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.MonthlyOverride;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Offset;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Payout;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitRefusal.Reason;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** What a refused chit gives beside its sentence (W-878): 20 instalments of 50,000 from 1 January 2026, 9,00,000 of a 10,00,000 prize paid with the tenth. */
@Tag("unit")
class ChitRefusalTest {

    private static final Payout TENTH = new Payout(new BigDecimal("900000"), 10, null);
    private static final String OVERRIDE = "overrides.instalmentNumber";
    private static final String OFFSET = "difference.offsets.month";

    @Test
    void calculate_whenTheLengthIsAtFault_saysWhichWay() {
        // When / Then
        assertThat(facts(chit(null, null, null, TENTH, null, null))).isEqualTo(of(Reason.LENGTH_MISSING, "instalmentCount"));
        assertThat(facts(chit(20, 18, null, TENTH, null, null))).isEqualTo(of(Reason.LENGTHS_DIFFER, "instalmentCount"));
        assertThat(facts(chit(null, 0, null, TENTH, null, null))).isEqualTo(of(Reason.LENGTH_OUT_OF_RANGE, "instalmentCount"));
        assertThat(facts(chit(1201, null, null, TENTH, null, null))).isEqualTo(of(Reason.LENGTH_OUT_OF_RANGE, "instalmentCount"));
    }

    @Test
    void calculate_whenAnInstalmentIsAtFault_namesIt() {
        // Given
        MonthlyOverride third = new MonthlyOverride(3, new BigDecimal("40000"));
        Offset eleventh = new Offset(11, new BigDecimal("1000"));

        // When / Then
        assertThat(facts(chit(20, null, List.of(third, third), TENTH, null, null))).isEqualTo(at(Reason.INSTALMENT_LISTED_TWICE, OVERRIDE, 3));
        assertThat(facts(chit(20, null, List.of(new MonthlyOverride(21, BigDecimal.ONE)), TENTH, null, null)))
                .isEqualTo(at(Reason.INSTALMENT_OUTSIDE_CHIT, OVERRIDE, 21));
        assertThat(facts(chit(20, null, null, new Payout(new BigDecimal("900000"), 22, null), null, null)))
                .isEqualTo(at(Reason.INSTALMENT_OUTSIDE_CHIT, "payout.monthNumber", 22));
        assertThat(facts(chit(20, null, null, TENTH, new Difference(null, null, null, new Credit(23, BigDecimal.ONE)), null)))
                .isEqualTo(at(Reason.INSTALMENT_OUTSIDE_CHIT, "difference.subscriberCredit.month", 23));
        assertThat(facts(chit(20, null, null, TENTH, offsets(new Offset(24, BigDecimal.ONE)), null)))
                .isEqualTo(at(Reason.INSTALMENT_OUTSIDE_CHIT, OFFSET, 24));
        assertThat(facts(chit(20, null, null, TENTH, offsets(eleventh, eleventh), null))).isEqualTo(at(Reason.INSTALMENT_LISTED_TWICE, OFFSET, 11));
        assertThat(facts(chit(20, null, null, TENTH, offsets(new Offset(9, BigDecimal.ONE)), null)))
                .isEqualTo(at(Reason.OFFSET_BEFORE_PAYOUT, OFFSET, 9));
    }

    /** Instalment 11 is 50,000; a credit of 2,500 leaves 47,500 of it. */
    @Test
    void calculate_whenAnAmountIsTooMuch_givesTheMostItMayBe() {
        // Given
        Difference overPrize = new Difference(new BigDecimal("100000.01"), null, null, null);
        Difference overCredit = new Difference(null, null, null, new Credit(11, new BigDecimal("50000.01")));
        Difference overOffset = new Difference(null, null, List.of(new Offset(11, new BigDecimal("47500.01"))),
                new Credit(11, new BigDecimal("2500")));

        // When / Then
        tooMuch(overPrize, Reason.MORE_THAN_THE_PRIZE, "payout.amount", Optional.empty(), "1000000");
        tooMuch(overCredit, Reason.MORE_THAN_THE_INSTALMENT, "difference.subscriberCredit.amount", Optional.of(11), "50000");
        tooMuch(overOffset, Reason.MORE_THAN_THE_INSTALMENT, "difference.offsets.amount", Optional.of(11), "47500");
    }

    @Test
    void calculate_whenThePayoutsDayOrTheBenchmarkIsAtFault_saysWhich() {
        // Given
        Payout bothDays = new Payout(new BigDecimal("900000"), 10, LocalDate.of(2026, 10, 1));
        Difference sameDay = new Difference(null, new Deferred(BigDecimal.ONE, LocalDate.of(2026, 10, 1)), null, null);

        // When / Then
        assertThat(facts(chit(20, null, null, bothDays, null, null))).isEqualTo(of(Reason.PAYOUT_DAY_NEEDED, "payout"));
        assertThat(facts(chit(20, null, null, TENTH, sameDay, null))).isEqualTo(of(Reason.DEFERRED_NOT_AFTER_PAYOUT, "difference.deferred.date"));
        assertThat(facts(chit(20, null, null, TENTH, null, new BigDecimal("-1")))).isEqualTo(of(Reason.BENCHMARK_TOO_LOW, "benchmark"));
    }

    private static void tooMuch(Difference difference, Reason reason, String field, Optional<Integer> instalment, String atMost) {
        ChitRefusal refusal = (ChitRefusal) facts(chit(20, null, null, TENTH, difference, null));
        assertThat(refusal.reason()).isEqualTo(reason);
        assertThat(refusal.field()).isEqualTo(field);
        assertThat(refusal.instalment()).isEqualTo(instalment);
        assertThat(refusal.atMost().orElseThrow()).isEqualByComparingTo(atMost);
    }

    private static Object facts(ChitMonthlyRequest request) {
        return RefusalFacts.of(() -> new ChitMonthlyCalculator().calculate(request));
    }

    private static ChitRefusal of(Reason reason, String field) {
        return new ChitRefusal(reason, field, Optional.empty(), Optional.empty());
    }

    private static ChitRefusal at(Reason reason, String field, int instalment) {
        return new ChitRefusal(reason, field, Optional.of(instalment), Optional.empty());
    }

    private static Difference offsets(Offset... offsets) {
        return new Difference(null, null, List.of(offsets), null);
    }

    private static ChitMonthlyRequest chit(Integer count, Integer months, List<MonthlyOverride> overrides, Payout payout, Difference difference,
                                           BigDecimal benchmark) {
        LocalDate first = LocalDate.of(2026, 1, 1);
        return new ChitMonthlyRequest(new BigDecimal("1000000"), count, null, months, first, new BigDecimal("50000"), overrides, payout, difference,
                benchmark, first, null);
    }
}
