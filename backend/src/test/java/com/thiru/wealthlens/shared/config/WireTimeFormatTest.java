package com.thiru.wealthlens.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Every time a route answers is written as UTC with {@code Z}, whatever pattern a field still carries (W-403, D-958). */
class WireTimeFormatTest {

    private static final LocalDateTime STORED = LocalDateTime.of(2027, 6, 10, 8, 0, 0, 123_000_000);

    /** A response field with the pattern responses carried before W-403. */
    record Stale(@JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime at) {
    }

    record Maybe(Optional<LocalDateTime> at) {
    }

    private static JsonMapper wire() {
        JsonMapper.Builder builder = JsonMapper.builder();
        new WireTimeFormat().utcTimesOnTheWire().customize(builder);
        return builder.build();
    }

    @Test
    void write_whenALocalDateTimeIsAnswered_writesItAsUtcToTheSecond() {
        // When
        String json = wire().writeValueAsString(STORED);

        // Then — the stored UTC value, its milliseconds dropped, marked Z
        assertThat(json).isEqualTo("\"2027-06-10T08:00:00Z\"");
    }

    @Test
    void write_whenAFieldCarriesAnOlderPattern_writesUtcAnyway() {
        // When
        String json = wire().writeValueAsString(new Stale(STORED));

        // Then
        assertThat(json).isEqualTo("{\"at\":\"2027-06-10T08:00:00Z\"}");
    }

    @Test
    void write_whenTheTimeIsOptional_writesUtcOrNull() {
        // When
        String present = wire().writeValueAsString(new Maybe(Optional.of(STORED)));
        String absent = wire().writeValueAsString(new Maybe(Optional.empty()));

        // Then
        assertThat(present).isEqualTo("{\"at\":\"2027-06-10T08:00:00Z\"}");
        assertThat(absent).isEqualTo("{\"at\":null}");
    }

    @Test
    void write_whenAnInstantIsAnswered_writesItAsUtcToTheSecond() {
        // Given — 2027-06-10T13:30:00.5 at +05:30 is 08:00:00.5 UTC
        Instant instant = Instant.parse("2027-06-10T08:00:00.500Z");

        // When
        String json = wire().writeValueAsString(instant);

        // Then
        assertThat(json).isEqualTo("\"2027-06-10T08:00:00Z\"");
    }
}
