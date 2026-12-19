package com.thiru.wealthlens.portfolio.dto;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Inclusive covered islands and the uncovered days between them, in date order. */
public record CoverageTimeline(List<Range> islands, List<Range> gaps) {

    public CoverageTimeline {
        islands = List.copyOf(islands);
        gaps = List.copyOf(gaps);
    }

    public record Range(LocalDate coversFrom, LocalDate coversTo) {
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
