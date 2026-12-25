package com.thiru.wealthlens.tax.planning.jobs;

import java.time.LocalDateTime;

/** One open job refusal as the owner reads it (W-488 C2a; no @JsonFormat per W-403). */
public record JobFailureResponse(String id, String job, String subject, String reason, LocalDateTime failedAt) {

    public static JobFailureResponse from(JobFailure entity) {
        return new JobFailureResponse(entity.getId(), entity.getJob(), entity.getSubject(), entity.getReason(), entity.getFailedAt());
    }
}
