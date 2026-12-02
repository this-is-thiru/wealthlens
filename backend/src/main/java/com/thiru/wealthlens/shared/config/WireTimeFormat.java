package com.thiru.wealthlens.shared.config;

import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * Every time a route answers is written as UTC with {@code Z}, to the second (W-403, D-958 (3)), so a front end can show it in
 * the business zone without guessing. It rests on D-958 (1): every time the app keeps is UTC, so a {@link LocalDateTime} is
 * read as UTC. Only Spring's HTTP mapper is customised; the mappers that write stored JSON build their own and are unchanged,
 * so nothing stored changes. A field's own {@code @JsonFormat} pattern is not consulted.
 */
@Configuration
public class WireTimeFormat {

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern(TCollectionUtil.UTC_DATE_TIME_FORMAT);

    @Bean
    JsonMapperBuilderCustomizer utcTimesOnTheWire() {
        SimpleModule module = new SimpleModule("utc-times-on-the-wire");
        module.addSerializer(LocalDateTime.class, new UtcLocalDateTime());
        module.addSerializer(Instant.class, new UtcInstant());
        return builder -> builder.addModule(module);
    }

    private static final class UtcLocalDateTime extends ValueSerializer<LocalDateTime> {

        @Override
        public void serialize(LocalDateTime value, JsonGenerator generator, SerializationContext context) {
            generator.writeString(UTC.format(value.truncatedTo(ChronoUnit.SECONDS)));
        }
    }

    private static final class UtcInstant extends ValueSerializer<Instant> {

        @Override
        public void serialize(Instant value, JsonGenerator generator, SerializationContext context) {
            generator.writeString(UTC.format(value.truncatedTo(ChronoUnit.SECONDS).atOffset(ZoneOffset.UTC)));
        }
    }
}
