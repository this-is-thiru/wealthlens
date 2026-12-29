package com.thiru.wealthlens.shared.dto;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.Optional;

/** The days a caller narrows a list or its totals to, both ends included, so a list and its totals refuse the same ranges (W-648). */
public record DatePeriod(LocalDate from, LocalDate to) {

    /**
     * The period two optional request parameters name, empty when neither is given.
     *
     * @throws BadRequestException if only one bound is supplied, or the range runs backwards. A half-open range reads as "since April"
     *                             to one caller and "up to April" to another, and guessing wrong looks like missing rows
     */
    public static Optional<DatePeriod> of(LocalDate from, LocalDate to) {
        if ((from == null) != (to == null)) {
            throw FilterRefusal.inField(FilterRefusal.Reason.DAY_MISSING, from == null ? "from" : "to", "A date range needs both from and to, or neither");
        }
        if (from == null) {
            return Optional.empty();
        }
        if (from.isAfter(to)) {
            throw FilterRefusal.inField(FilterRefusal.Reason.DAYS_REVERSED, "to", "Date range starts after it ends: " + from + " is after " + to);
        }
        return Optional.of(new DatePeriod(from, to));
    }

    public boolean contains(LocalDate date) {
        return date != null && !date.isBefore(from) && !date.isAfter(to);
    }
}
