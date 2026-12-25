package com.thiru.wealthlens.tax.planning.jobs;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface JobFailureRepository extends JpaRepository<JobFailure, String> {

    Optional<JobFailure> findFirstByJobAndSubject(String job, String subject);

    @Transactional
    long deleteBySubject(String subject);

    @Transactional
    long deleteBySubjectIn(Collection<String> subjects);

    @Transactional
    long deleteByFailedAtLessThanEqual(LocalDateTime cutoff);
}
