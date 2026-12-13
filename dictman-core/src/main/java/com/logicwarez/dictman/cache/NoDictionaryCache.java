package com.logicwarez.dictman.cache;

import java.util.Map;
import java.util.function.Function;

import com.logicwarez.dictman.Snapshot;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryCache;

/** No cache ({@code dictman.cache.type: none}): every read loads from the store. For tests and debugging. */
public class NoDictionaryCache implements DictionaryCache {

    @Override
    public <S extends Snapshot> S get(CacheKey key, Function<CacheKey, S> loader) {
        return loader.apply(key);
    }

    @Override
    public void evict(CacheKey key, long revision) {
    }

    @Override
    public void evictAllTenants(CacheKey.Kind kind, String code, long globalRevision) {
    }

    @Override
    public void clear() {
    }

    @Override
    public Map<CacheKey, Long> cachedRevisions() {
        return Map.of();
    }
}
