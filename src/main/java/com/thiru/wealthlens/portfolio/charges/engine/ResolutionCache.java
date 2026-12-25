package com.thiru.wealthlens.portfolio.charges.engine;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The answers a resolver has already given, misses included, each kept for a few minutes (W-307).
 *
 * <p>A resolver is also told to forget them when a card or profile is written, but that happens inside the writer's
 * transaction: a trade priced before the commit caches the old answer again. The time limit is what ends such an answer.
 */
final class ResolutionCache<K, V> {

    /** Choices, not sourced figures (W-307, C2a). */
    private static final int MAXIMUM_ANSWERS = 10_000;
    private static final Duration KEPT_FOR = Duration.ofMinutes(5);

    private final Cache<K, Optional<V>> answers;

    ResolutionCache(Supplier<Instant> now) {
        this.answers = Caffeine.newBuilder()
                .maximumSize(MAXIMUM_ANSWERS)
                .expireAfterWrite(KEPT_FOR)
                .ticker(() -> TimeUnit.MILLISECONDS.toNanos(now.get().toEpochMilli()))
                .build();
    }

    Optional<V> get(K key, Function<K, Optional<V>> select) {
        return answers.get(key, select);
    }

    void clear() {
        answers.invalidateAll();
    }
}
