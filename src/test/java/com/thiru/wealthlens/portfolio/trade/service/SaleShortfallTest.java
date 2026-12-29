package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal.Shortage;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** What a refused sale tells a page about the shares missing (W-887). */
class SaleShortfallTest {

    private static final LocalDate SOLD_ON = LocalDate.of(2024, 5, 2);

    @Test
    void facts_whenSomeDaysAreInNoFile_givesTheSharesAndThoseDays() {
        // Given — 10 held, 15 sold, and no file covers February 2024
        LocalDate first = LocalDate.of(2024, 2, 1);
        LocalDate last = LocalDate.of(2024, 2, 29);

        // When / Then
        assertThat(new SaleShortfall(SOLD_ON, 10, 15, Optional.of(new Range(first, last))).facts())
                .isEqualTo(new Shortage(10, 15, Optional.of(first), Optional.of(last)));
        assertThat(new SaleShortfall(SOLD_ON, 10, 15, Optional.empty()).facts())
                .isEqualTo(new Shortage(10, 15, Optional.empty(), Optional.empty()));
    }
}
