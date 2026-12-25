package com.thiru.wealthlens.tax.engine.input;

import static com.thiru.wealthlens.tax.engine.input.InputRefusals.refusal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.ProvidentFundPayout.EndOfService;
import com.thiru.wealthlens.tax.engine.input.ProvidentFundPayout.Fund;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What an entered provident fund payout refuses (W-460). */
class ProvidentFundPayoutTest {

    private static final Money NIL = Money.ZERO;
    private static final Money LAKH = Money.of("100000");

    private static ProvidentFundPayout entry(Fund fund, Money paid, Money moved, int years, EndOfService endedBy, Money deducted) {
        return new ProvidentFundPayout(fund, paid, moved, NIL, years, endedBy, deducted);
    }

    @Test
    void new_whenEveryFactIsGiven_keepsThem() {
        // When
        ProvidentFundPayout entry = entry(Fund.EPF_SCHEME, LAKH, NIL, 3, EndOfService.ILL_HEALTH, LAKH);

        // Then
        assertThat(entry.paid()).isEqualTo(LAKH);
        assertThat(entry.serviceYears()).isEqualTo(3);
    }

    static Stream<Arguments> refusals() {
        EndOfService other = EndOfService.ANY_OTHER_REASON;
        Fund epf = Fund.EPF_SCHEME;
        Money negative = Money.of("-1");
        return Stream.of(
                refusal("fund null", () -> entry(null, LAKH, NIL, 3, other, NIL), "needs its fund"),
                refusal("endedBy null", () -> entry(epf, LAKH, NIL, 3, null, NIL), "needs its fund"),
                refusal("paid null", () -> entry(epf, null, NIL, 3, other, NIL), "needs every figure"),
                refusal("moved negative", () -> entry(epf, LAKH, negative, 3, other, NIL), "needs every figure"),
                refusal("years negative", () -> entry(epf, LAKH, NIL, -1, other, NIL), "may not be negative"),
                refusal("nothing paid or moved", () -> entry(epf, NIL, NIL, 3, other, NIL), "needs an amount"),
                refusal("deducted above paid", () -> entry(epf, LAKH, NIL, 3, other, Money.of("100001")), "may not exceed"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusals")
    void new_whenAFieldIsBad_isRefused(String badField, ThrowingCallable construct, String message) {
        // When / Then
        assertThatThrownBy(construct).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }
}
