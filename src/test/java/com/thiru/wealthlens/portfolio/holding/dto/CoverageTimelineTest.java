package com.thiru.wealthlens.portfolio.holding.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Resolved;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Source;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CoverageTimelineTest {

    @Test
    void lastBlockingDayBefore_whenBothEdgesAreStated_usesOnlyDaysBeforeTheSale() {
        List<Range> gaps = CoverageTimeline.blockingGaps(List.of(
                period("2024-04-01", "2024-09-30", Source.STATED),
                period("2025-06-01", "2025-09-30", Source.STATED)));

        assertThat(CoverageTimeline.lastBlockingDayBefore(gaps, LocalDate.parse("2025-06-10")))
                .contains(LocalDate.parse("2025-05-31"));
        assertThat(CoverageTimeline.lastBlockingDayBefore(gaps, LocalDate.parse("2024-08-01"))).isEmpty();
        assertThat(CoverageTimeline.lastBlockingDayBefore(gaps, LocalDate.parse("2025-05-15")))
                .contains(LocalDate.parse("2025-05-14"));
    }

    @Test
    void blockingGaps_whenEitherEdgeComesFromRows_leavesTheGapNonblocking() {
        Resolved may = period("2025-05-05", "2025-05-29", Source.ROWS);

        assertThat(CoverageTimeline.blockingGaps(List.of(period("2025-04-03", "2025-04-28", Source.ROWS), may)))
                .isEmpty();
        assertThat(CoverageTimeline.blockingGaps(List.of(period("2025-04-01", "2025-04-30", Source.STATED), may)))
                .isEmpty();
    }

    private static Resolved period(String from, String to, Source source) {
        return new Resolved(new Range(LocalDate.parse(from), LocalDate.parse(to)), source);
    }
}
