package com.thiru.wealthlens.identity.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class ProcessingLogFilterTest {

    @Mock
    private ProcessingRecordRepository records;

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void doFilter_whenAPersonIsSignedIn_savesARowWithNoIdOfItsOwnSoNothingIsLookedUpFirst() throws Exception {
        // Given
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("anu@example.com", "", "ROLE_USER"));
        ProcessingLogFilter filter = new ProcessingLogFilter(records, Clock.fixed(Instant.parse("2027-06-10T08:00:00Z"), ZoneOffset.UTC));

        // When
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/me/portfolio/stocks"), new MockHttpServletResponse(), new MockFilterChain());

        // Then
        ArgumentCaptor<ProcessingRecord> saved = ArgumentCaptor.forClass(ProcessingRecord.class);
        verify(records).save(saved.capture());
        assertThat(saved.getValue().getId()).isNull();
        assertThat(saved.getValue().getPrincipal()).isEqualTo("anu@example.com");
        assertThat(saved.getValue().getRecordedAt()).isEqualTo(LocalDateTime.parse("2027-06-10T08:00:00"));
    }
}
