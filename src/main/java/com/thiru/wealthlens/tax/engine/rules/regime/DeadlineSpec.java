package com.thiru.wealthlens.tax.engine.rules.regime;

import java.util.Optional;

/**
 * When a choice or a claim must be made by.
 *
 * <p>Resolved against the tax calendar rather than stored as a date, so that a deadline stays
 * correct when a due date is extended — which happens most years.
 *
 * <p>Also used by the claim catalogue ({@code 22-claim-catalogue.md} C4), which is why this is a
 * shared type rather than a field on {@link ElectionProtocol}.
 */
public sealed interface DeadlineSpec {

    /**
     * The due date of the return of income, as the named provision fixes it — s.263(1), or s.139(1) before TY 2026-27. The
     * pack says a deadline is the return's (W-389b), so a draft's due date answers it with no list of sections in code.
     *
     * @param section as cited, e.g. {@code "263(1)"}
     * @param reading what the deadline rests on where the law does not state it in terms, told to whoever it bars (W-626);
     *     empty where the law states it
     */
    record ReturnDueDate(String section, Optional<String> reading) implements DeadlineSpec {

        public ReturnDueDate {
            if (section == null || section.isBlank()) {
                throw new IllegalArgumentException("ReturnDueDate must name the provision that fixes the return's due date");
            }
            if (reading == null || reading.filter(String::isBlank).isPresent()) {
                throw new IllegalArgumentException("ReturnDueDate's reading is empty where the law states the deadline, never blank");
            }
        }
    }

    /** Whenever the return is furnished, with no separate date of its own. */
    record WithTheReturn() implements DeadlineSpec {}

    /**
     * No deadline, because nothing has to be done.
     *
     * <p><b>Not stated by the design.</b> Added because {@code ElectionProtocol.deadline} is not
     * optional and {@link ElectionKind#DEFAULT_NO_ACTION} — the regime you get by doing nothing —
     * has no deadline to state. The alternative was making the field optional, which contradicts
     * {@code 17-regime-lifecycle.md} L3's declared shape.
     */
    record NoDeadline() implements DeadlineSpec {}
}
