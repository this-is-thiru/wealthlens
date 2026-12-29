package com.thiru.wealthlens.portfolio.charges.dto.response;

/** A {@link ChargeReconciliationResponse} without its rows: every total covers the whole report, whatever page of it is read (W-665). */
public record ChargeReconciliationTotals(
        double totalComputed,
        double totalEntered,
        double totalDelta,
        int comparableCount,
        int unresolvedCount,
        int notEnteredCount,
        int transactionsWithoutComputation) {

    public static ChargeReconciliationTotals of(ChargeReconciliationResponse report) {
        return new ChargeReconciliationTotals(report.totalComputed(), report.totalEntered(), report.totalDelta(),
                report.comparableCount(), report.unresolvedCount(), report.notEnteredCount(), report.transactionsWithoutComputation());
    }
}
