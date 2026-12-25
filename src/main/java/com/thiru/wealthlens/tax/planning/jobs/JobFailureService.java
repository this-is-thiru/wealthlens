package com.thiru.wealthlens.tax.planning.jobs;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The owner's view of the jobs' dead letter: listing open refusals newest first, and dismissing one once acted on (W-488 C2a). */
@Service
@RequiredArgsConstructor
public class JobFailureService {

    private final JobFailureRepository failures;

    /** Every open refusal, newest first, id breaking a tie, a page at a time. */
    public Page<JobFailure> list(Pageable pageable) {
        return failures.findAll(PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "failedAt").and(Sort.by("id"))));
    }

    /** Removes one failure once acted on; false when no failure carries {@code id}. */
    @Transactional
    public boolean dismiss(String id) {
        if (!failures.existsById(id)) {
            return false;
        }
        failures.deleteById(id);
        return true;
    }
}
