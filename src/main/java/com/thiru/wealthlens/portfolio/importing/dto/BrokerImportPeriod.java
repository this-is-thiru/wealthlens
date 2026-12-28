package com.thiru.wealthlens.portfolio.importing.dto;

import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.format.annotation.DateTimeFormat;

/** The optional inclusive dates stated alongside a broker export. */
public record BrokerImportPeriod(
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate coversFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate coversTo) {

    public enum Source {
        STATED,
        ROWS
    }

    public record Resolved(Range range, Source source) {
    }

    /** A valid stated period makes a file with no rows meaningful. */
    public boolean isStated() {
        if ((coversFrom == null) != (coversTo == null)) {
            throw ImportRefusal.of(ImportRefusal.Reason.PERIOD_NOT_VALID, "Send coversFrom and coversTo together");
        }
        if (coversFrom != null && coversFrom.isAfter(coversTo)) {
            throw ImportRefusal.of(ImportRefusal.Reason.PERIOD_NOT_VALID, "coversFrom is after coversTo");
        }
        return coversFrom != null;
    }

    public Optional<Resolved> resolve(BrokerTradebook tradebook) {
        Stream<RowDate> rows = Stream.concat(
                tradebook.trades().stream().map(trade -> new RowDate(trade.row(), trade.tradeDate())),
                tradebook.credits().stream().map(credit -> new RowDate(credit.row(), credit.statementDate())));
        if (isStated()) {
            rows.filter(row -> row.date().isBefore(coversFrom) || row.date().isAfter(coversTo))
                    .min(Comparator.comparingInt(RowDate::number)).ifPresent(row -> {
                        throw ImportRefusal.outsidePeriod(row.number(), row.date(), "Row " + row.number() + ", Trade Date: " + row.date()
                                + " is outside the stated period " + coversFrom + " to " + coversTo);
                    });
            return Optional.of(new Resolved(new Range(coversFrom, coversTo), Source.STATED));
        }
        List<LocalDate> dates = rows.map(RowDate::date).sorted().toList();
        return dates.isEmpty() ? Optional.empty()
                : Optional.of(new Resolved(new Range(dates.getFirst(), dates.getLast()), Source.ROWS));
    }

    private record RowDate(int number, LocalDate date) {
    }
}
