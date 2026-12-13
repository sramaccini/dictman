package com.logicwarez.dictman.spi;

import java.util.Map;
import java.util.function.Function;

import com.logicwarez.dictman.Snapshot;

/**
 * Pluggable cache of whole dictionaries and mappings. Implementations: none, local (Caffeine), Redis with a near
 * cache, adapter on a Spring {@code CacheManager}. An application can declare its own bean.
 *
 * <p>Revisions come from one sequence and only grow: after {@link #evict(CacheKey, long)} a copy older than the
 * given revision must never be served again, even if a slow loader puts it back.
 */
public interface DictionaryCache {

    /** Cached snapshot, or the one produced by the loader. Concurrent misses on the same key should load once. */
    <S extends Snapshot> S get(CacheKey key, Function<CacheKey, S> loader);

    /** Drops the copies of the key with a revision lower than the given one. */
    void evict(CacheKey key, long revision);

    /** After a global write: drops the views of every tenant whose global revision is lower than the given one. */
    void evictAllTenants(CacheKey.Kind kind, String code, long globalRevision);

    void clear();

    /** Keys held by this node with their effective revision, for the periodic revision check. */
    Map<CacheKey, Long> cachedRevisions();
}
