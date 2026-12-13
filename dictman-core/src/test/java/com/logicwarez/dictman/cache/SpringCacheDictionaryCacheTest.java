package com.logicwarez.dictman.cache;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCache;

import com.logicwarez.dictman.DictionarySnapshot;
import com.logicwarez.dictman.spi.CacheKey;

import static org.assertj.core.api.Assertions.assertThat;

class SpringCacheDictionaryCacheTest {

    private static DictionarySnapshot snapshot(String tenant, long global, long tenantRevision) {
        return new DictionarySnapshot("d", null, tenant, global, tenantRevision, List.of());
    }

    @Test
    void cachesEvictsAndRefusesStaleCopies() {
        SpringCacheDictionaryCache cache = new SpringCacheDictionaryCache(new ConcurrentMapCache("dictman"));
        CacheKey key = CacheKey.dictionary(null, "d");
        AtomicInteger loads = new AtomicInteger();
        cache.get(key, k -> {
            loads.incrementAndGet();
            return snapshot(null, 1, 0);
        });
        cache.get(key, k -> {
            loads.incrementAndGet();
            return snapshot(null, 1, 0);
        });
        assertThat(loads).hasValue(1);
        assertThat(cache.cachedRevisions()).containsEntry(key, 1L);

        cache.evict(key, 2);
        assertThat(cache.cachedRevisions()).isEmpty();
        DictionarySnapshot served = cache.get(key, k -> snapshot(null, 2, 0));
        assertThat(served.revision()).isEqualTo(2);
    }

    @Test
    void globalWriteEvictsTheTenantsSeenByThisNode() {
        SpringCacheDictionaryCache cache = new SpringCacheDictionaryCache(new ConcurrentMapCache("dictman"));
        cache.get(CacheKey.dictionary("a", "d"), k -> snapshot("a", 1, 3));
        cache.get(CacheKey.dictionary("b", "d"), k -> snapshot("b", 1, 0));
        cache.evictAllTenants(CacheKey.Kind.DICTIONARY, "d", 5);
        assertThat(cache.cachedRevisions()).isEmpty();
        DictionarySnapshot reloaded = cache.get(CacheKey.dictionary("a", "d"), k -> snapshot("a", 5, 3));
        assertThat(reloaded.globalRevision()).isEqualTo(5);
    }
}
