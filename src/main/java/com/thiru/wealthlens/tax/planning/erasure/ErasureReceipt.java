package com.thiru.wealthlens.tax.planning.erasure;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * What a user is told when they ask for a profile to be erased (W-235): what will be erased, that nothing is kept after
 * {@code eraseOn}, why it is held until then, and who answers questions (r.9). {@code erasedAt} is when it was done, absent until
 * then. Times are UTC.
 */
public record ErasureReceipt(
        String profileId,
        LocalDateTime requestedAt,
        LocalDateTime eraseOn,
        List<String> erased,
        String heldUntilThen,
        Optional<LocalDateTime> erasedAt,
        String contact) {

    static final List<String> ERASED = List.of("the profile", "its family members, employers, landlords, lenders and bank accounts",
            "every draft of every year, filed or not, with its revisions and computations", "its regime election history",
            "the record of each time any of these was read");

    static final String HELD = "Until then the data is kept unread and unprocessed: the Digital Personal Data Protection Rules, 2025"
            + " r.8(3) require the data and the logs of any processing to be kept for one year from that processing. Nothing is kept"
            + " after it.";

    public ErasureReceipt {
        erased = List.copyOf(erased);
    }
}
