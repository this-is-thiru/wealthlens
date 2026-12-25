package com.thiru.wealthlens.tax.planning.documents.store;

import com.thiru.wealthlens.tax.planning.isolation.ChildLimits;
import java.time.Duration;
import java.time.Period;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Operational limits on an uploaded document ({@code DR 14} O6; W-131b, D-762 C3a), not tax law, so they live in the profile
 * yamls rather than a rule pack.
 *
 * @param maxBytes O6's "20 MB per file", as bytes
 * @param maxPages O6's "50 pages"
 * @param orphanAfter how old stored bytes no document names must be before they are deleted, so an upload in flight is never taken
 * @param parseBudget how long one parse may run before it is a failed attempt (O6's wall-clock budget; W-131c, D-764 C3a)
 * @param enabled whether the documents endpoints answer at all: off until a scan and isolation exist (W-131d1, D-765 C2a)
 * @param scan where the malware scanner listens (W-131e)
 * @param isolation the limits of the child process that reads a PDF (W-131f)
 */
@ConfigurationProperties(prefix = "app.tax.documents")
public record DocumentSettings(long maxBytes, int maxPages, Period orphanAfter, Duration parseBudget, boolean enabled, Scan scan,
        Isolation isolation) {

    /**
     * ClamAV's {@code clamd}, run beside the application on the same host ({@code DR 14} O6; W-131e C1a).
     *
     * @param enabled whether uploads are scanned at all: off in staging and prod until a scanner is affordable, the owner's
     *     decision against O6 (W-131h C1a); the other checks run either way
     * @param timeout how long clamd may take to accept the connection, and then to answer each read
     */
    public record Scan(boolean enabled, String host, int port, Duration timeout) {
    }

    /**
     * The child process that reads an uploaded PDF ({@code DR 14} O6, "Parsing isolation"; W-131f C4). Its wall clock in the parse
     * job is {@link DocumentSettings#parseBudget()}.
     *
     * @param heapMebibytes the child's {@code -Xmx}
     * @param cpuSeconds the child's {@code ulimit -t}
     * @param uploadReadBudget the wall clock for the page count read at upload
     * @param maxReplyBytes the most the application reads back from the child
     */
    public record Isolation(int heapMebibytes, int cpuSeconds, Duration uploadReadBudget, int maxReplyBytes) {

        /** What {@code IsolatedChild} sets from these. */
        public ChildLimits limits() {
            return new ChildLimits(heapMebibytes, cpuSeconds, maxReplyBytes);
        }
    }
}
