package com.thiru.wealthlens.identity.privacy;

import java.time.LocalDateTime;
import java.util.List;

/**
 * A breach as the owner manages it (W-237c): the notice, who it went to, and the steps towards the Board.
 *
 * @param id the breach
 * @param text what each affected user is told
 * @param becameAwareAt when the owner became aware of it, UTC
 * @param scope who was affected
 * @param affected the emails it was posted to
 * @param postedAt when it was posted, UTC
 * @param board the steps towards the Board
 */
public record BreachCase(
        String id,
        BreachText text,
        LocalDateTime becameAwareAt,
        BreachScope scope,
        List<String> affected,
        LocalDateTime postedAt,
        BoardSteps board) {

    public BreachCase {
        affected = List.copyOf(affected);
    }
}
