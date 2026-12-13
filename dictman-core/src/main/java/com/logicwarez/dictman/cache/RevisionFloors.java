package com.logicwarez.dictman.cache;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.logicwarez.dictman.Snapshot;
import com.logicwarez.dictman.spi.CacheKey;

/**
 * Lowest revision a cached snapshot may have after an eviction, per key and per (kind, code) for global writes.
 * A loader that started before a write can finish after the eviction and put an old snapshot back: the floors let
 * the cache recognize it and load again. Grows with the number of keys, not with the number of writes.
 */
public final class RevisionFloors {

    private record Code(CacheKey.Kind kind, String code) {
    }

    private final Map<CacheKey, Long> keyFloors = new ConcurrentHashMap<>();
    private final Map<Code, Long> globalFloors = new ConcurrentHashMap<>();

    public void raise(CacheKey key, long revision) {
        keyFloors.merge(key, revision, Math::max);
    }

    public void raiseGlobal(CacheKey.Kind kind, String code, long globalRevision) {
        globalFloors.merge(new Code(kind, code), globalRevision, Math::max);
    }

    /** The snapshot is older than a write already evicted. */
    public boolean stale(CacheKey key, Snapshot snapshot) {
        Long keyFloor = keyFloors.get(key);
        if (keyFloor != null && snapshot.revision() < keyFloor) {
            return true;
        }
        Long globalFloor = globalFloors.get(new Code(key.kind(), key.code()));
        return globalFloor != null && snapshot.globalRevision() < globalFloor;
    }

    public void clear() {
        keyFloors.clear();
        globalFloors.clear();
    }
}
