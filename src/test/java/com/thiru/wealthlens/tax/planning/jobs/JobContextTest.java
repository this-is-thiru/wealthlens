package com.thiru.wealthlens.tax.planning.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Open refusals are updated in place rather than duplicated on every run (W-488 C1a). */
class JobContextTest {

    @Test
    void refuse_whenAnOpenFailureExistsForTheSameJobAndSubject_updatesItRatherThanInsertAnother() {
        // Given
        JobFailureRepository failures = mock(JobFailureRepository.class);
        JobFailure open = new JobFailure();
        open.setId("failure-1");
        open.setJob("gazette-watch");
        open.setSubject("tax_gazette_cursor");
        open.setReason("old reason");
        open.setFailedAt(LocalDateTime.of(2026, 12, 1, 9, 0));
        when(failures.findFirstByJobAndSubject("gazette-watch", "tax_gazette_cursor")).thenReturn(Optional.of(open));
        Clock clock = Clock.fixed(Instant.parse("2026-12-06T10:30:00Z"), ZoneOffset.UTC);
        JobContext context = new JobContext("gazette-watch", clock, () -> true, failures);

        // When
        context.refuse("tax_gazette_cursor", "no cursor: seed it");

        // Then
        ArgumentCaptor<JobFailure> saved = ArgumentCaptor.forClass(JobFailure.class);
        verify(failures).save(saved.capture());
        assertThat(saved.getValue()).isSameAs(open);
        assertThat(saved.getValue().getId()).isEqualTo("failure-1");
        assertThat(saved.getValue().getReason()).isEqualTo("no cursor: seed it");
        assertThat(saved.getValue().getFailedAt()).isEqualTo(LocalDateTime.of(2026, 12, 6, 10, 30));
    }

    @Test
    void refuse_whenNoOpenFailureExists_insertsANewOne() {
        // Given
        JobFailureRepository failures = mock(JobFailureRepository.class);
        when(failures.findFirstByJobAndSubject("staleness-sweep", "draft d1")).thenReturn(Optional.empty());
        Clock clock = Clock.fixed(Instant.parse("2026-12-06T10:30:00Z"), ZoneOffset.UTC);
        JobContext context = new JobContext("staleness-sweep", clock, () -> true, failures);

        // When
        context.refuse("draft d1", "no shipped pack");

        // Then
        ArgumentCaptor<JobFailure> saved = ArgumentCaptor.forClass(JobFailure.class);
        verify(failures).save(saved.capture());
        assertThat(saved.getValue().getId()).isNull();
        assertThat(saved.getValue().getJob()).isEqualTo("staleness-sweep");
        assertThat(saved.getValue().getSubject()).isEqualTo("draft d1");
        assertThat(saved.getValue().getReason()).isEqualTo("no shipped pack");
        assertThat(saved.getValue().getFailedAt()).isEqualTo(LocalDateTime.of(2026, 12, 6, 10, 30));
    }
}
