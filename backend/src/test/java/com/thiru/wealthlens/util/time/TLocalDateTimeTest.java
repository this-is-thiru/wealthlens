package com.thiru.wealthlens.util.time;

import com.thiru.wealthlens.shared.util.time.TLocalDateTime;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class TLocalDateTimeTest {

    @Test
    void testNow() {
        LocalDateTime time = TLocalDateTime.now();

        Assertions.assertNotNull(time);
    }

    @Test
    void testOfZonedDateTime() {
        LocalDateTime input = LocalDateTime.now();
        LocalDateTime time = TLocalDateTime.atUtc(input, "Asia/Kolkata");

        Assertions.assertEquals(time.plusHours(5).plusMinutes(30), input);
    }
}
