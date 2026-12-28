package com.thiru.wealthlens.shared.overview;

import java.util.List;

/** What waits for an admin in one part of the app (W-808): each part counts its own, so no module opens up to another for a number. */
public interface WaitingForAdmin {

    List<WaitingCount> waiting();
}
