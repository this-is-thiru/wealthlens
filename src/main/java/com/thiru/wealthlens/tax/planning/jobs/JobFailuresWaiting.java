package com.thiru.wealthlens.tax.planning.jobs;

import com.thiru.wealthlens.shared.overview.WaitingCount;
import com.thiru.wealthlens.shared.overview.WaitingForAdmin;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Job refusals nobody has dismissed (W-808). */
@Component
@RequiredArgsConstructor
class JobFailuresWaiting implements WaitingForAdmin {

    private final JobFailureRepository failures;

    @Override
    public List<WaitingCount> waiting() {
        return List.of(new WaitingCount("JOB_FAILURES", failures.count()));
    }
}
