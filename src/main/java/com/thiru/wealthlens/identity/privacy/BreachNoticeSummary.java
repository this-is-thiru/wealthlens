package com.thiru.wealthlens.identity.privacy;

import java.time.LocalDateTime;

/**
 * A past breach in the owner's list (W-810); who was affected is named only in its report.
 *
 * @param id the breach
 * @param description what happened, as the affected users read it
 * @param becameAwareAt when the owner became aware of it, UTC
 * @param scope who was affected
 * @param affectedCount how many of the affected users still have an account, since an erased one is taken off the notice
 * @param postedAt when it was posted, UTC
 * @param board the steps towards the Board
 */
public record BreachNoticeSummary(
        String id,
        String description,
        LocalDateTime becameAwareAt,
        BreachScope scope,
        int affectedCount,
        LocalDateTime postedAt,
        BoardSteps board) {
}
