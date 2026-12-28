package com.thiru.wealthlens.shared.overview;

import java.util.List;

/** Everything that waits for an admin, by name (W-808). */
public record AdminOverview(List<WaitingCount> waiting) {

    public AdminOverview {
        waiting = List.copyOf(waiting);
    }
}
