package com.thiru.wealthlens.shared.util.time;


import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.NonNull;

@UtilityClass
public class TLocalDateTime {

    public static final String COMPLETE_DATE_TIME_FORMAT = "yyyy-MM-dd'T'HH:mm:ss.SSS";

    public static LocalDateTime now() {
        ZonedDateTime zonedDateTime = ZonedDateTime.now(ZoneId.of("UTC"));
        return zonedDateTime.toLocalDateTime();
    }

    public static LocalDateTime atUtc(LocalDateTime dateTime, String timezoneId) {
        return atGivenZone(dateTime, timezoneId, "UTC");
    }

    public static LocalDateTime atGivenZone(LocalDateTime dateTime, String fromZoneId, String toZoneId) {
        ZonedDateTime fromZonedDateTime = dateTime.atZone(ZoneId.of(fromZoneId));
        ZonedDateTime toZonedDateTime = fromZonedDateTime.withZoneSameInstant(ZoneId.of(toZoneId));
        return toZonedDateTime.toLocalDateTime();
    }

    public static String format(@NonNull LocalDateTime localDateTime, @NonNull String pattern) {

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern, Locale.US);
        return localDateTime.format(formatter);
    }
}
