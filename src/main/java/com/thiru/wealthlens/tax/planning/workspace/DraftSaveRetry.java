package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.core.retry.Retryable;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Saves a draft again when the save collided with another save of the same revision (W-310, D-620).
 *
 * <p>Two saves at one revision both insert that revision number, which is unique per draft. The loser's insert
 * fails while the winner's transaction is still open (under PostgreSQL, once its bounded wait on the winner's row
 * times out — {@link DraftService}'s save sets the bound), so reading the draft at that moment still shows the old
 * revision and no competing change — a 409 built then would name no conflicting path, which {@code DR 11} F5's
 * client takes as "nothing overlaps". Running the save again instead lands in {@link DraftService#patch}'s own
 * revision check once the winner commits, or applies if the winner rolled back; the failed attempt left nothing,
 * because its transaction rolled back.
 *
 * <p>Sits outside {@link DraftService}'s transactions, so each attempt is a transaction of its own. The answer, a
 * saved draft or a 409 carrying it, is recorded as a read here ({@code DR 14} O1.1, W-480): a 409's transaction has
 * rolled back, so a read recorded inside it would be lost.
 */
@Component
@RequiredArgsConstructor
public class DraftSaveRetry {

    /**
     * The policy of {@code TradeCollisionRetry} (W-269): at most 20 + 40 + 80 + 160 + 320 ms of waiting, far inside a
     * client's timeout. A choice, not a sourced figure (W-310 plan).
     */
    private static final RetryPolicy ON_COLLISION = RetryPolicy.builder()
            .maxRetries(5)
            .delay(Duration.ofMillis(20))
            .multiplier(2)
            .maxDelay(Duration.ofMillis(500))
            .jitter(Duration.ofMillis(10))
            .predicate(DraftSaveRetry::isCollision)
            .build();

    private final RetryTemplate retryTemplate = new RetryTemplate(ON_COLLISION);
    private final DraftService draftService;
    private final TaxAccessLog taxAccessLog;

    /**
     * {@link DraftService#patch}, run again while it collides with another save of the same revision.
     *
     * @throws DraftConflictException as {@code patch} does, or when every attempt collided, saying the other save had
     *                                not finished
     */
    public DraftView patch(String email, String draftId, int expectedRevision, JsonNode patch) {
        return retried(email, draftId, () -> draftService.patch(email, draftId, expectedRevision, patch));
    }

    /** {@link DraftService#importInto}, run again as {@link #patch} is (W-133b). */
    public DraftView importInto(String email, String draftId, int expectedRevision, JsonNode patch, WorkbookImport imported) {
        return retried(email, draftId, () -> draftService.importInto(email, draftId, expectedRevision, patch, imported));
    }

    private DraftView retried(String email, String draftId, Retryable<DraftView> save) {
        try {
            DraftView saved = attempted(email, draftId, save);
            taxAccessLog.record(email, ReadSubject.DRAFT, draftId);
            return saved;
        } catch (DraftConflictException conflict) {
            taxAccessLog.record(email, ReadSubject.DRAFT, draftId);
            throw conflict;
        }
    }

    private DraftView attempted(String email, String draftId, Retryable<DraftView> save) {
        try {
            return retryTemplate.execute(save);
        } catch (RetryException stopped) {
            Throwable last = stopped.getCause();
            if (isCollision(last)) {
                throw draftService.conflictAfterRace(email, draftId);
            }
            if (last instanceof RuntimeException unchecked) {
                throw unchecked;
            }
            if (last instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("A draft save failed with a checked exception, which none declares", last);
        }
    }

    /** The revision insert refused by the winner's committed row, or its wait on the uncommitted one timed out. */
    private static boolean isCollision(Throwable failure) {
        return failure instanceof DataIntegrityViolationException || failure instanceof CannotAcquireLockException;
    }
}
