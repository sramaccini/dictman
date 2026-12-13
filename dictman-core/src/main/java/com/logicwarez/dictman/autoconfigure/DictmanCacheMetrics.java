package com.logicwarez.dictman.autoconfigure;

import com.logicwarez.dictman.cache.HasNearCache;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.spi.DictionaryCache;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;

/**
 * Metrics of the local cache (also the near cache of the Redis provider): {@code dictman.cache.gets} with
 * {@code result=hit|miss}, {@code dictman.cache.loads}, {@code dictman.cache.evictions}, {@code dictman.cache.size}.
 * Other providers expose their own metrics.
 */
public class DictmanCacheMetrics implements MeterBinder {

    private final DictionaryCache cache;

    public DictmanCacheMetrics(DictionaryCache cache) {
        this.cache = cache;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        LocalDictionaryCache local = localOf(cache);
        if (local == null) {
            return;
        }
        FunctionCounter.builder("dictman.cache.gets", local, c -> c.stats().hitCount()).tag("result", "hit")
                .description("Snapshot reads served by the local cache").register(registry);
        FunctionCounter.builder("dictman.cache.gets", local, c -> c.stats().missCount()).tag("result", "miss")
                .description("Snapshot reads that needed a load").register(registry);
        FunctionCounter.builder("dictman.cache.loads", local, c -> c.stats().loadCount())
                .description("Snapshot loads").register(registry);
        FunctionCounter.builder("dictman.cache.evictions", local, c -> c.stats().evictionCount())
                .description("Snapshots evicted for size or age").register(registry);
        Gauge.builder("dictman.cache.size", local, LocalDictionaryCache::size)
                .description("Snapshots held in memory").register(registry);
    }

    private static LocalDictionaryCache localOf(DictionaryCache cache) {
        if (cache instanceof LocalDictionaryCache local) {
            return local;
        }
        if (cache instanceof HasNearCache near) {
            return near.nearCache();
        }
        return null;
    }
}
