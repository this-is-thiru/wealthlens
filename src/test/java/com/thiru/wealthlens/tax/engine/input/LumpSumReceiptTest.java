package com.thiru.wealthlens.tax.engine.input;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt.EarlierYear;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt.Nature;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** A receipt relieved at the earlier years' average rate (Rules 2026 r.73(1) Table Sl. 2 – 5; W-089a1). */
class LumpSumReceiptTest {

    private static final EarlierYear Y2 = new EarlierYear(TaxYearId.of(2025), Money.of("2000000"), Money.of("300000"));

    @Test
    void new_whenTheEarlierYearsChangeAfterwards_keepsItsOwnCopy() {
        // Given
        List<EarlierYear> entered = new ArrayList<>(List.of(Y2));
        LumpSumReceipt receipt = receipt(Money.of("900000"), Optional.of(20), entered);

        // When
        entered.clear();

        // Then
        assertThat(receipt.earlierYears()).containsExactly(Y2);
    }

    @Test
    void new_whenTheAmountIsNil_isRefused() {
        // When / Then
        assertThatThrownBy(() -> receipt(Money.ZERO, Optional.of(20), List.of(Y2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be above nil");
    }

    @Test
    void new_whenTheServiceIsNegative_isRefused() {
        // When / Then
        assertThatThrownBy(() -> receipt(Money.of("900000"), Optional.of(-1), List.of(Y2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("may not be negative");
    }

    @Test
    void new_whenTheUnexpiredTermIsNegative_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new LumpSumReceipt(Nature.TERMINATION_COMPENSATION, Money.of("900000"), Optional.of(5),
                Optional.of(-1), false, List.of(Y2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("may not be negative");
    }

    @Test
    void new_whenAnEarlierYearIsListedTwice_isRefusedNamingIt() {
        // When / Then
        assertThatThrownBy(() -> receipt(Money.of("900000"), Optional.of(20), List.of(Y2, Y2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lists " + TaxYearId.of(2025).label() + " twice");
    }

    @Test
    void new_whenAFieldIsMissing_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new LumpSumReceipt(Nature.GRATUITY, Money.of("900000"), null, Optional.empty(), false,
                List.of(Y2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("needs its nature, amount and earlier years");
    }

    @Test
    void earlierYear_whenTheTaxIsNegative_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new EarlierYear(TaxYearId.of(2025), Money.of("2000000"), Money.of("-1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("may not be negative");
    }

    @Test
    void earlierYear_whenAFieldIsMissing_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new EarlierYear(null, Money.of("2000000"), Money.of("300000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("needs the year");
    }

    private static LumpSumReceipt receipt(Money amount, Optional<Integer> serviceYears, List<EarlierYear> earlierYears) {
        return new LumpSumReceipt(Nature.GRATUITY, amount, serviceYears, Optional.empty(), false, earlierYears);
    }
}
