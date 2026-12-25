package com.thiru.wealthlens.identity.privacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class BreachNoticeServiceTest {

    private static final String EMAIL = "reader@example.com";

    @Mock
    private BreachNoticeRepository notices;

    @Mock
    private BreachIntimationRepository intimations;

    @Mock
    private RegisteredUsers registeredUsers;

    @Mock
    private PrivacySettings privacy;

    @Spy
    private Clock clock = Clock.fixed(Instant.parse("2026-11-30T04:30:00Z"), ZoneOffset.UTC);

    @InjectMocks
    private BreachNoticeService service;

    @Test
    void noticesFor_whenTheUserHasTwoNotices_readsThemInOneQueryNewestFirst() {
        // Given -- two intimations, newest first as the repository orders them (W-388e)
        when(intimations.findByEmailOrderByPostedAtDesc(EMAIL))
                .thenReturn(List.of(intimation("notice-new", 2026, 11), intimation("notice-old", 2026, 10)));
        when(notices.findAllById(any())).thenReturn(List.of(notice("notice-old"), notice("notice-new")));

        // When
        List<UserBreachNotice> answer = service.noticesFor(EMAIL);

        // Then
        assertEquals(List.of("notice-new", "notice-old"), answer.stream().map(UserBreachNotice::id).toList());
        verify(notices, times(1)).findAllById(any());
        verify(notices, never()).findById(anyString());
    }

    private static BreachIntimation intimation(String noticeId, int year, int month) {
        BreachIntimation intimation = new BreachIntimation();
        intimation.setNoticeId(noticeId);
        intimation.setEmail(EMAIL);
        intimation.setPostedAt(LocalDateTime.of(year, month, 1, 9, 0));
        return intimation;
    }

    private static BreachNotice notice(String id) {
        BreachNotice notice = new BreachNotice();
        notice.setId(id);
        notice.setDescription("description");
        notice.setConsequences("consequences");
        notice.setMitigation("mitigation");
        notice.setSafetyMeasures("safety measures");
        return notice;
    }
}
