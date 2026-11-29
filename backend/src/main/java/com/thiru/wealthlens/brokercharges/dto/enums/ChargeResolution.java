package com.thiru.wealthlens.brokercharges.dto.enums;

import java.util.List;

/**
 * Why a charge computation produced the lines it did — or produced none.
 *
 * <p>Recorded on every stored computation so that an absent charge is queryable rather than merely
 * logged. This matters most when a user backfills historical transactions: a year with no rate card
 * on file would otherwise accrue nothing at all, and a warning in a log file scrolls away long
 * before anyone notices the gap.
 */
public enum ChargeResolution {

    /** A rate card applied and produced at least one line. */
    RESOLVED,

    /** A rate card applied but no rule matched the event, side or eligibility. */
    NO_MATCHING_RULES,

    /** No rate card covers this broker, instrument and segment on this transaction date. */
    NO_SCHEDULE,

    /**
     * A rate card applied, but the instrument carries no charge profile. Scheme-level charges such
     * as exit load could not be assessed even though broker charges were.
     */
    NO_INSTRUMENT_PROFILE,

    /**
     * The broker's card applied, but no statutory card covers this trade's scope and date (D-380,
     * D-382), so the law's charges (securities transaction tax, stamp duty, GST) could not be
     * assessed. The broker's own lines are still priced; the figure is short by whatever the law
     * levies.
     */
    NO_STATUTORY_SCHEDULE,

    /**
     * A rate card applied, but a rule on it was priced at nothing for want of a fact it needs — a value no band of a slab
     * holds, an amount the trade does not carry (W-382b, D-1090). The other lines are priced; the figure is short by that
     * rule, so it is not an answer the engine stands behind.
     */
    RULE_NOT_PRICED,

    /**
     * The computation depends on facts that may still change — user history, or FIFO lots not yet
     * uploaded. Correct as of now, but a candidate for recomputation.
     *
     * <p><b>Nothing sets this today.</b> It was written by the batch upload path, which was removed
     * with the backfill: ADR-32 means transactions are never re-driven, so no caller prices a batch
     * that could reach back before what is already recorded. Kept because it is the right name for
     * that state if batching returns, and because it costs nothing to leave in the enum.
     */
    PROVISIONAL,

    /**
     * The transaction arose from a corporate action and no rule opted in to charging it. Bonus
     * shares, split allotments and demerger entitlements are issued free and must attract no
     * brokerage, tax or duty.
     *
     * <p>Recorded explicitly rather than left as an empty result, so that a zero charge on a
     * corporate action is visibly deliberate rather than indistinguishable from a missing rate card.
     */
    CORPORATE_ACTION_EXEMPT;

    /**
     * The resolutions under which the engine did not reach an answer it stands behind.
     *
     * <p>{@code NO_MATCHING_RULES} belongs here because a card can resolve and still price nothing: it
     * has an active rule for the event, but none that applies, because of the trade's side or a rule's
     * eligibility condition. A card with no active rule for the event is not chosen at all (W-304), so
     * an unscoped maintenance card no longer stands in for a missing trade card; that trade is
     * {@code NO_SCHEDULE}.
     *
     * <p>{@code CORPORATE_ACTION_EXEMPT} is deliberately absent: a bonus allotment charging nothing
     * is an answer, not a gap.
     */
    public static final List<ChargeResolution> UNRESOLVED =
            List.of(NO_SCHEDULE, NO_INSTRUMENT_PROFILE, NO_STATUTORY_SCHEDULE, RULE_NOT_PRICED, NO_MATCHING_RULES, PROVISIONAL);

    /** Whether the engine reached a figure it stands behind. */
    public boolean isUnresolved() {
        return UNRESOLVED.contains(this);
    }
}
