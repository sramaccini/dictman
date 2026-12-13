package com.logicwarez.dictman.support;

import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryCache;
import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.spi.Invalidation;
import com.logicwarez.dictman.spi.InvalidationBus;

/**
 * Keeps the cache of this node in step with the writes: after a local commit, on the messages of the other nodes and
 * in the periodic revision check that covers messages lost during a disconnection.
 */
public class CacheInvalidator {

    private static final Log log = LogFactory.getLog(CacheInvalidator.class);

    private final DictionaryCache cache;
    private final InvalidationBus bus;
    private final DictionaryStore store;
    private final String nodeId;

    public CacheInvalidator(DictionaryCache cache, InvalidationBus bus, DictionaryStore store, String nodeId) {
        this.cache = cache;
        this.bus = bus;
        this.store = store;
        this.nodeId = nodeId;
        bus.subscribe(this::onMessage);
    }

    /** After the commit of a local write: evicts here and tells the other nodes. */
    public void afterWrite(CacheKey.Kind kind, String code, String tenant, long revision) {
        Invalidation message = new Invalidation(nodeId, kind, code, tenant, revision);
        apply(message);
        try {
            bus.publish(message);
        } catch (RuntimeException e) {
            // The other nodes catch up with the revision check
            log.warn("dictman: invalidation of " + kind + " " + code + " not published: " + e);
        }
    }

    void onMessage(Invalidation message) {
        if (!nodeId.equals(message.origin())) {
            apply(message);
        }
    }

    private void apply(Invalidation message) {
        if (message.global()) {
            cache.evictAllTenants(message.kind(), message.code(), message.revision());
        } else {
            cache.evict(new CacheKey(message.kind(), message.tenant(), message.code()), message.revision());
        }
    }

    /**
     * Compares the revisions held in cache with those of the store and evicts the stale ones.
     *
     * @return number of keys evicted
     */
    public int checkRevisions() {
        Map<CacheKey, Long> cached = cache.cachedRevisions();
        if (cached.isEmpty()) {
            return 0;
        }
        int evicted = 0;
        Map<CacheKey, Long> current = store.revisions(cached.keySet());
        for (Map.Entry<CacheKey, Long> e : cached.entrySet()) {
            long now = current.getOrDefault(e.getKey(), -1L);
            if (now < 0 || now > e.getValue()) {
                // Deleted: a floor just above the cached copy, so a re-created dictionary is not blocked
                cache.evict(e.getKey(), now < 0 ? e.getValue() + 1 : now);
                evicted++;
            }
        }
        if (evicted > 0) {
            log.info("dictman: revision check evicted " + evicted + " stale cache entries");
        }
        return evicted;
    }
}
