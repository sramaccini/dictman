package com.logicwarez.dictman.redis;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import com.logicwarez.dictman.Snapshot;
import com.logicwarez.dictman.cache.HasNearCache;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryCache;

/**
 * Two levels: a Caffeine near cache on each node and the snapshots shared in Redis. A miss of the near cache reads
 * Redis, a miss of Redis loads from the database and writes Redis. Concurrent misses on a node load once.
 *
 * <p>Layout: hash {@code <prefix><d|m>:<code>:<tenant or ~>} with fields {@code rev}, {@code grev}, {@code data} and
 * {@code floor}; string {@code <prefix>floor:<d|m>:<code>} with the global floor. The Lua scripts refuse to store a
 * snapshot older than a floor or than the stored copy, so a slow node cannot put back an evicted version.
 *
 * <p>If Redis does not answer, reads fall back to the database and the near cache: slower, never failing.
 */
public class RedisDictionaryCache implements DictionaryCache, HasNearCache {

    private static final Log log = LogFactory.getLog(RedisDictionaryCache.class);
    private static final String GLOBAL = "~";
    private static final long LOG_EVERY_MILLIS = 60_000;

    /** KEYS: data key, global floor key. ARGV: rev, grev, data, ttl millis. */
    private static final DefaultRedisScript<Long> PUT = new DefaultRedisScript<>("""
            local floor = tonumber(redis.call('HGET', KEYS[1], 'floor') or '0')
            local gfloor = tonumber(redis.call('GET', KEYS[2]) or '0')
            local current = tonumber(redis.call('HGET', KEYS[1], 'rev') or '-1')
            local rev = tonumber(ARGV[1])
            if rev < floor or tonumber(ARGV[2]) < gfloor or rev < current then return 0 end
            redis.call('HSET', KEYS[1], 'rev', ARGV[1], 'grev', ARGV[2], 'data', ARGV[3])
            redis.call('PEXPIRE', KEYS[1], ARGV[4])
            return 1""", Long.class);

    /** KEYS: data key. ARGV: rev, ttl millis. */
    private static final DefaultRedisScript<Long> EVICT = new DefaultRedisScript<>("""
            local rev = tonumber(ARGV[1])
            local current = tonumber(redis.call('HGET', KEYS[1], 'rev') or '-1')
            if current < rev then redis.call('HDEL', KEYS[1], 'rev', 'grev', 'data') end
            local floor = tonumber(redis.call('HGET', KEYS[1], 'floor') or '0')
            if rev > floor then redis.call('HSET', KEYS[1], 'floor', ARGV[1]) end
            redis.call('PEXPIRE', KEYS[1], ARGV[2])
            return 1""", Long.class);

    /** KEYS: global floor key. ARGV: grev, ttl millis. */
    private static final DefaultRedisScript<Long> RAISE_GLOBAL = new DefaultRedisScript<>("""
            local current = tonumber(redis.call('GET', KEYS[1]) or '0')
            if tonumber(ARGV[1]) > current then redis.call('SET', KEYS[1], ARGV[1]) end
            redis.call('PEXPIRE', KEYS[1], ARGV[2])
            return 1""", Long.class);

    /** KEYS: data key. ARGV: grev. */
    private static final DefaultRedisScript<Long> DROP_OLDER_GLOBAL = new DefaultRedisScript<>("""
            local grev = tonumber(redis.call('HGET', KEYS[1], 'grev') or '-1')
            if grev >= 0 and grev < tonumber(ARGV[1]) then redis.call('HDEL', KEYS[1], 'rev', 'grev', 'data') end
            return 1""", Long.class);

    private final StringRedisTemplate redis;
    private final LocalDictionaryCache near;
    private final SnapshotCodec codec;
    private final String prefix;
    private final long ttlMillis;
    private final AtomicLong lastFailureLog = new AtomicLong();

    public RedisDictionaryCache(StringRedisTemplate redis, LocalDictionaryCache near,
                                tools.jackson.databind.json.JsonMapper json, String prefix, Duration ttl) {
        this.redis = redis;
        this.near = near;
        this.codec = new SnapshotCodec(json);
        this.prefix = prefix;
        this.ttlMillis = ttl == null || ttl.isZero() || ttl.isNegative() ? Duration.ofHours(1).toMillis()
                : ttl.toMillis();
    }

    @Override
    public LocalDictionaryCache nearCache() {
        return near;
    }

    String dataKey(CacheKey key) {
        return prefix + kind(key.kind()) + ":" + key.code() + ":" + (key.tenant() == null ? GLOBAL : key.tenant());
    }

    private String floorKey(CacheKey.Kind kind, String code) {
        return prefix + "floor:" + kind(kind) + ":" + code;
    }

    private static String kind(CacheKey.Kind kind) {
        return kind == CacheKey.Kind.DICTIONARY ? "d" : "m";
    }

    @Override
    public <S extends Snapshot> S get(CacheKey key, Function<CacheKey, S> loader) {
        return near.get(key, k -> fromRedisOrLoad(k, loader));
    }

    @SuppressWarnings("unchecked")
    private <S extends Snapshot> S fromRedisOrLoad(CacheKey key, Function<CacheKey, S> loader) {
        String dataKey = dataKey(key);
        try {
            Object data = redis.opsForHash().get(dataKey, "data");
            if (data != null) {
                return (S) codec.read(data.toString());
            }
        } catch (RuntimeException e) {
            failure("read", e);
        }
        S loaded = loader.apply(key);
        try {
            redis.execute(PUT, List.of(dataKey, floorKey(key.kind(), key.code())),
                    Long.toString(loaded.revision()), Long.toString(loaded.globalRevision()), codec.write(loaded),
                    Long.toString(ttlMillis));
        } catch (RuntimeException e) {
            failure("write", e);
        }
        return loaded;
    }

    @Override
    public void evict(CacheKey key, long revision) {
        near.evict(key, revision);
        try {
            redis.execute(EVICT, List.of(dataKey(key)), Long.toString(revision), Long.toString(ttlMillis));
        } catch (RuntimeException e) {
            failure("evict", e);
        }
    }

    @Override
    public void evictAllTenants(CacheKey.Kind kind, String code, long globalRevision) {
        near.evictAllTenants(kind, code, globalRevision);
        try {
            redis.execute(RAISE_GLOBAL, List.of(floorKey(kind, code)), Long.toString(globalRevision),
                    Long.toString(ttlMillis));
            List<String> keys = new ArrayList<>();
            ScanOptions options = ScanOptions.scanOptions().match(escape(prefix + kind(kind) + ":" + code + ":") + "*")
                    .count(500).build();
            try (Cursor<String> cursor = redis.scan(options)) {
                cursor.forEachRemaining(keys::add);
            }
            for (String dataKey : keys) {
                redis.execute(DROP_OLDER_GLOBAL, List.of(dataKey), Long.toString(globalRevision));
            }
        } catch (RuntimeException e) {
            failure("evict", e);
        }
    }

    /** Glob-escapes the fixed part of a SCAN pattern. */
    private static String escape(String literal) {
        return literal.replaceAll("([*?\\[\\]\\\\])", "\\\\$1");
    }

    @Override
    public void clear() {
        near.clear();
    }

    @Override
    public Map<CacheKey, Long> cachedRevisions() {
        return near.cachedRevisions();
    }

    /** Logs at most once a minute: a Redis outage must not flood the log. */
    private void failure(String operation, RuntimeException e) {
        long now = System.currentTimeMillis();
        long last = lastFailureLog.get();
        if (now - last > LOG_EVERY_MILLIS && lastFailureLog.compareAndSet(last, now)) {
            log.warn("dictman: Redis " + operation + " failed, using the database and the near cache: " + e);
        }
    }
}
