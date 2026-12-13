package com.logicwarez.dictman.cache;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.logicwarez.dictman.Snapshot;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryCache;

/**
 * In-memory cache on Caffeine: the default provider ({@code dictman.cache.type: local}) and the near cache of the
 * distributed providers. Concurrent misses on a key load once (Caffeine's atomic compute).
 */
public class LocalDictionaryCache implements DictionaryCache {

    private final Cache<CacheKey, Snapshot> cache;
    private final RevisionFloors floors = new RevisionFloors();

    public LocalDictionaryCache(long maximumSize, Duration ttl) {
        Caffeine<Object, Object> builder = Caffeine.newBuilder().maximumSize(maximumSize).recordStats();
        if (ttl != null && !ttl.isZero() && !ttl.isNegative()) {
            builder.expireAfterWrite(ttl);
        }
        this.cache = builder.build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <S extends Snapshot> S get(CacheKey key, Function<CacheKey, S> loader) {
        Snapshot snapshot = cache.get(key, loader);
        if (floors.stale(key, snapshot)) {
            // Loaded before a write that has already been evicted: drop it and load once more
            cache.asMap().remove(key, snapshot);
            snapshot = cache.get(key, loader);
            if (floors.stale(key, snapshot)) {
                // The store is behind the eviction (e.g. a replica): serve it, but do not keep it
                cache.asMap().remove(key, snapshot);
            }
        }
        return (S) snapshot;
    }

    /** Puts a snapshot obtained elsewhere (e.g. from Redis), unless it is older than an eviction. */
    public void put(CacheKey key, Snapshot snapshot) {
        if (!floors.stale(key, snapshot)) {
            cache.asMap().merge(key, snapshot, (old, nu) -> nu.revision() >= old.revision() ? nu : old);
        }
    }

    /** Snapshot held for the key, or null. */
    public Snapshot getIfPresent(CacheKey key) {
        Snapshot snapshot = cache.getIfPresent(key);
        return snapshot == null || floors.stale(key, snapshot) ? null : snapshot;
    }

    @Override
    public void evict(CacheKey key, long revision) {
        floors.raise(key, revision);
        cache.asMap().computeIfPresent(key, (k, s) -> s.revision() < revision ? null : s);
    }

    @Override
    public void evictAllTenants(CacheKey.Kind kind, String code, long globalRevision) {
        floors.raiseGlobal(kind, code, globalRevision);
        cache.asMap().entrySet().removeIf(e -> e.getKey().kind() == kind && e.getKey().code().equals(code)
                && e.getValue().globalRevision() < globalRevision);
    }

    @Override
    public void clear() {
        cache.invalidateAll();
    }

    @Override
    public Map<CacheKey, Long> cachedRevisions() {
        Map<CacheKey, Long> result = new LinkedHashMap<>();
        cache.asMap().forEach((k, s) -> result.put(k, s.revision()));
        return result;
    }

    /** Caffeine statistics, for the metrics. */
    public CacheStats stats() {
        return cache.stats();
    }

    public long size() {
        return cache.estimatedSize();
    }
}
