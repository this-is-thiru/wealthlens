package com.thiru.wealthlens.tax.planning.isolation;

/**
 * What one child process may use ({@code DR 14} O6, "Parsing isolation"): the limits {@link IsolatedChild} sets, apart from the
 * wall clock, which each caller passes with the bytes. Its own type so the Gazette watch (W-398f) and an upload each give theirs.
 *
 * @param heapMebibytes the child's {@code -Xmx}
 * @param cpuSeconds the child's {@code ulimit -t}
 * @param maxReplyBytes the most the application reads back from the child
 */
public record ChildLimits(int heapMebibytes, int cpuSeconds, int maxReplyBytes) {
}
