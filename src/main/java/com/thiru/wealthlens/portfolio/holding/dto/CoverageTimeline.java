package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Resolved;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Source;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Inclusive covered islands and the uncovered days between them, in date order. */
public record CoverageTimeline(List<Range> islands, List<Range> gaps) {

    public CoverageTimeline {
        islands = List.copyOf(islands);
        gaps = List.copyOf(gaps);
    }

    public record Range(LocalDate coversFrom, LocalDate coversTo) {
    }

    public static List<Range> blockingGaps(List<Resolved> periods) {
        List<Range> stated = periods.stream().filter(period -> period.source() == Source.STATED)
                .map(Resolved::range).toList();
        Set<LocalDate> starts = stated.stream().map(Range::coversFrom).collect(Collectors.toSet());
        Set<LocalDate> ends = stated.stream().map(Range::coversTo).collect(Collectors.toSet());
        return merge(periods.stream().map(Resolved::range).toList()).gaps().stream()
                .filter(gap -> ends.contains(gap.coversFrom().minusDays(1)) && starts.contains(gap.coversTo().plusDays(1)))
                .toList();
    }

    public static Optional<Range> blockingGapBefore(List<Range> gaps, LocalDate saleDate) {
        return gaps.reversed().stream().filter(gap -> gap.coversFrom().isBefore(saleDate)).findFirst();
    }

    public static Optional<LocalDate> lastBlockingDayBefore(List<Range> gaps, LocalDate saleDate) {
        return blockingGapBefore(gaps, saleDate).map(gap ->
                gap.coversTo().isBefore(saleDate) ? gap.coversTo() : saleDate.minusDays(1));
    }

    public static CoverageTimeline merge(List<Range> periods) {
        List<Range> ordered = periods.stream().sorted(Comparator.comparing(Range::coversFrom)).toList();
        List<Range> islands = new ArrayList<>();
        List<Range> gaps = new ArrayList<>();
        for (Range period : ordered) {
            if (islands.isEmpty()) {
                islands.add(period);
                continue;
            }
            Range last = islands.getLast();
            if (ChronoUnit.DAYS.between(last.coversTo(), period.coversFrom()) > 1) {
                gaps.add(new Range(last.coversTo().plusDays(1), period.coversFrom().minusDays(1)));
                islands.add(period);
            } else if (period.coversTo().isAfter(last.coversTo())) {
                islands.set(islands.size() - 1, new Range(last.coversFrom(), period.coversTo()));
            }
        }
        return new CoverageTimeline(islands, gaps);
    }
}
