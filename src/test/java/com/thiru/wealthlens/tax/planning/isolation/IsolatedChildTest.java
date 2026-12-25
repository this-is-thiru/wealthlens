package com.thiru.wealthlens.tax.planning.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** W-484 (W-351b B-13): the reply cap holds however the reply's read and the child's exit interleave. */
class IsolatedChildTest {

    private static final int CAP_BYTES = 4 * 1024 * 1024;
    /** Runs enough that the race shows: before W-484, 97 of 200 such runs were answered (W-484's probe). */
    private static final int RUNS = 50;

    @Test
    void run_whenTheChildExitsWhileAReplyOverTheCapIsStillBeingRead_refusesEveryReply() {
        // Given — a child that writes one byte past the cap and exits 0
        IsolatedChild child = writing(CAP_BYTES + 1);

        // When
        List<ChildReply> replies = IntStream.range(0, RUNS).mapToObj(run -> child.run("unused", new byte[0], Duration.ofSeconds(5)))
                .toList();

        // Then
        assertThat(replies).containsOnly(new ChildReply.Failed("The reader's reply was larger than " + CAP_BYTES + " bytes"));
    }

    @Test
    void run_whenTheReplyIsExactlyTheCap_answersIt() {
        // Given
        IsolatedChild child = writing(CAP_BYTES);

        // When
        ChildReply reply = child.run("unused", new byte[0], Duration.ofSeconds(5));

        // Then
        assertThat(reply).isInstanceOfSatisfying(ChildReply.Answered.class, answered -> assertThat(answered.bytes()).hasSize(CAP_BYTES));
    }

    private static IsolatedChild writing(int bytes) {
        return new IsolatedChild(new ChildLimits(64, 5, CAP_BYTES), List.of("/bin/sh", "-c", "head -c " + bytes + " /dev/zero", "sh"));
    }
}
