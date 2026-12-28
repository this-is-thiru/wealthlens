package com.thiru.wealthlens.shared.overview;

/**
 * How many things of one kind wait for an admin (W-808).
 *
 * @param name what waits, in capitals, e.g. {@code JOB_FAILURES}
 * @param count how many, zero included
 */
public record WaitingCount(String name, long count) {
}
