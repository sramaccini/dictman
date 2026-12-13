package com.logicwarez.dictman.cache;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.logicwarez.dictman.DictionarySnapshot;
import com.logicwarez.dictman.spi.CacheKey;

import static org.assertj.core.api.Assertions.assertThat;

class LocalDictionaryCacheTest {

    private static DictionarySnapshot snapshot(String tenant, long global, long tenantRevision) {
        return new DictionarySnapshot("d", null, tenant, global, tenantRevision, List.of());
    }

    @Test
    void evictKeepsNewerCopies() {
        LocalDictionaryCache cache = new LocalDictionaryCache(10, null);
        CacheKey key = CacheKey.dictionary(null, "d");
        cache.get(key, k -> snapshot(null, 5, 0));
        cache.evict(key, 5);
        assertThat(cache.cachedRevisions()).containsEntry(key, 5L);
        cache.evict(key, 6);
        assertThat(cache.cachedRevisions()).isEmpty();
    }

    @Test
    void staleLoadAfterEvictionIsNotServed() {
        LocalDictionaryCache cache = new LocalDictionaryCache(10, null);
        CacheKey key = CacheKey.dictionary(null, "d");
        cache.evict(key, 7); // a write committed while a slow loader was still reading revision 6
        AtomicInteger loads = new AtomicInteger();
        DictionarySnapshot served = cache.get(key, k -> loads.incrementAndGet() == 1 ? snapshot(null, 6, 0)
                : snapshot(null, 7, 0));
        assertThat(served.revision()).isEqualTo(7);
        assertThat(loads).hasValue(2);
    }

    @Test
    void globalWriteEvictsEveryTenant() {
        LocalDictionaryCache cache = new LocalDictionaryCache(10, null);
        cache.get(CacheKey.dictionary(null, "d"), k -> snapshot(null, 3, 0));
        cache.get(CacheKey.dictionary("a", "d"), k -> snapshot("a", 3, 9));
        cache.get(CacheKey.dictionary("b", "d"), k -> snapshot("b", 3, 0));
        cache.get(CacheKey.dictionary("a", "other"), k -> new DictionarySnapshot("other", null, "a", 1, 0, List.of()));
        cache.evictAllTenants(CacheKey.Kind.DICTIONARY, "d", 10);
        assertThat(cache.cachedRevisions()).containsOnlyKeys(CacheKey.dictionary("a", "other"));
        DictionarySnapshot stale = cache.get(CacheKey.dictionary("a", "d"), k -> snapshot("a", 3, 9));
        assertThat(stale.globalRevision()).as("old global part reloaded until it is current").isEqualTo(3);
        assertThat(cache.cachedRevisions()).doesNotContainKey(CacheKey.dictionary("a", "d"));
    }

    @Test
    void concurrentMissesLoadOnce() throws InterruptedException {
        LocalDictionaryCache cache = new LocalDictionaryCache(10, null);
        CacheKey key = CacheKey.dictionary(null, "d");
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        Thread[] threads = new Thread[8];
        for (int i = 0; i < threads.length; i++) {
            threads[i] = Thread.ofVirtual().start(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                cache.get(key, k -> {
                    loads.incrementAndGet();
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return snapshot(null, 1, 0);
                });
            });
        }
        start.countDown();
        for (Thread t : threads) {
            t.join();
        }
        assertThat(loads).hasValue(1);
    }
}
