package com.thiru.wealthlens.testsupport;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** A clock each test sets, so a run can be placed on either side of a boundary. */
public final class SettableClock extends Clock {

    private Instant instant = Instant.parse("2026-11-06T06:30:00Z");
    private ZoneId zone = ZoneOffset.UTC;

    public void set(String isoInstant) {
        instant = Instant.parse(isoInstant);
    }

    /** The zone the clock reads in: the application's clock is in the business zone (D-958). */
    public void inZone(ZoneId readIn) {
        zone = readIn;
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(instant, zone);
    }

    @Override
    public Instant instant() {
        return instant;
    }
}
