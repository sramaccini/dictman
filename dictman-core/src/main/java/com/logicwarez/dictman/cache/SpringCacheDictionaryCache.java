package com.logicwarez.dictman.cache;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.springframework.cache.Cache;

import com.logicwarez.dictman.Snapshot;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryCache;

/**
 * Adapter on a Spring {@link Cache} ({@code dictman.cache.type: spring}) for providers dictman does not ship
 * (Infinispan, JCache, Hazelcast, …). The provider must keep the snapshots as Java objects or serialize them itself.
 * Revisions are honored only for the copies this node sees; the keys used by this node are remembered to evict the
 * views of all tenants.
 */
public class SpringCacheDictionaryCache implements DictionaryCache {

    private final Cache cache;
    private final RevisionFloors floors = new RevisionFloors();
    private final Set<CacheKey> keys = ConcurrentHashMap.newKeySet();

    public SpringCacheDictionaryCache(Cache cache) {
        this.cache = cache;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <S extends Snapshot> S get(CacheKey key, Function<CacheKey, S> loader) {
        keys.add(key);
        Snapshot snapshot = cache.get(key, () -> loader.apply(key));
        if (snapshot == null || floors.stale(key, snapshot)) {
            S fresh = loader.apply(key);
            cache.put(key, fresh);
            return fresh;
        }
        return (S) snapshot;
    }

    @Override
    public void evict(CacheKey key, long revision) {
        floors.raise(key, revision);
        cache.evict(key);
    }

    @Override
    public void evictAllTenants(CacheKey.Kind kind, String code, long globalRevision) {
        floors.raiseGlobal(kind, code, globalRevision);
        keys.stream().filter(k -> k.kind() == kind && k.code().equals(code)).forEach(cache::evict);
    }

    @Override
    public void clear() {
        cache.clear();
    }

    @Override
    public Map<CacheKey, Long> cachedRevisions() {
        Map<CacheKey, Long> result = new LinkedHashMap<>();
        for (CacheKey key : keys) {
            Cache.ValueWrapper value = cache.get(key);
            if (value != null && value.get() instanceof Snapshot s) {
                result.put(key, s.revision());
            }
        }
        return result;
    }
}
