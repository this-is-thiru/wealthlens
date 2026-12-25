package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import java.time.LocalDate;

/**
 * Thrown on the {@code BROKER_IMPORT} route when a late key's rebuild is refused ({@code REFUSED_NOT_REPLAYED} or
 * {@code REFUSED_V1_FLOW}), so the family transaction rolls back and re-runs with that key's earliest late row held
 * ({@code REBUILD_REFUSED}, W-586e e4 C2, D-1460).
 */
public class LateRebuildRefusedException extends RuntimeException {

    private final HoldingKey key;
    private final LocalDate earliestLateDate;
    private final String reason;

    public LateRebuildRefusedException(HoldingKey key, LocalDate earliestLateDate, String reason) {
        super(reason);
        this.key = key;
        this.earliestLateDate = earliestLateDate;
        this.reason = reason;
    }

    public HoldingKey key() {
        return key;
    }

    public LocalDate earliestLateDate() {
        return earliestLateDate;
    }

    public String reason() {
        return reason;
    }
}
