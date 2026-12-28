package com.thiru.wealthlens.identity.privacy;

import com.thiru.wealthlens.shared.overview.WaitingCount;
import com.thiru.wealthlens.shared.overview.WaitingForAdmin;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Grievances nobody has answered (W-808). */
@Component
@RequiredArgsConstructor
class GrievancesWaiting implements WaitingForAdmin {

    private final GrievanceRepository grievances;

    @Override
    public List<WaitingCount> waiting() {
        return List.of(new WaitingCount("UNANSWERED_GRIEVANCES", grievances.countByAnsweredAtIsNull()));
    }
}
