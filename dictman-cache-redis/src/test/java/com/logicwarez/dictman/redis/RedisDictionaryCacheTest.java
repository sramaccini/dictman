package com.logicwarez.dictman.redis;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.DictionaryAdmin;
import com.logicwarez.dictman.DictionarySnapshot;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.TenantResolver;
import com.logicwarez.dictman.support.CacheInvalidator;
import com.logicwarez.dictman.support.DefaultDictionaries;
import com.logicwarez.dictman.support.DefaultDictionaryAdmin;
import com.logicwarez.dictman.support.SnapshotLoader;
import com.logicwarez.dictman.support.TransactionRunner;
import com.logicwarez.dictman.testing.InMemoryDictionaryStore;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Two nodes sharing a store and a real Redis. Without Docker the test is skipped. */
@Testcontainers(disabledWithoutDocker = true)
class RedisDictionaryCacheTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4").withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeAll
    static void connect() {
        connectionFactory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)));
        connectionFactory.afterPropertiesSet();
        connectionFactory.start();
    }

    @AfterAll
    static void disconnect() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    private final InMemoryDictionaryStore store = new InMemoryDictionaryStore();
    private final String prefix = "dictman-test-" + UUID.randomUUID() + ":";

    record Node(Dictionaries dictionaries, DictionaryAdmin admin, RedisDictionaryCache cache,
                RedisMessageListenerContainer container) {
    }

    private Node node(String id) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.afterPropertiesSet();
        container.start();
        RedisDictionaryCache cache = new RedisDictionaryCache(new StringRedisTemplate(connectionFactory),
                new LocalDictionaryCache(100, null), JSON, prefix, Duration.ofMinutes(5));
        RedisInvalidationBus bus = new RedisInvalidationBus(new StringRedisTemplate(connectionFactory), container,
                JSON, prefix + "invalidation");
        CacheInvalidator invalidator = new CacheInvalidator(cache, bus, store, id);
        return new Node(new DefaultDictionaries(new SnapshotLoader(store), cache, TenantResolver.none(), true,
                Clock.systemUTC(), false),
                new DefaultDictionaryAdmin(store, invalidator, TransactionRunner.none(), TenantResolver.none(), true,
                        Optional::empty, e -> { }, Clock.systemUTC()), cache, container);
    }

    @Test
    void sharedSnapshotsAndInvalidation() throws Exception {
        Node a = node("a");
        Node b = node("b");
        try {
            a.admin().create(NewDictionary.of("color", "Colors"));
            a.admin().addEntry("color", new NewEntry("R", com.logicwarez.dictman.EntryValues.of("Red")
                    .withLabel("it", "Rosso").withAttribute("hex", "#f00")));
            assertThat(a.dictionaries().decode("color", "R")).contains("Red");
            long reads = store.entryReads();
            Entry fromRedis = b.dictionaries().entry("color", "R").orElseThrow();
            assertThat(store.entryReads()).as("node b served by Redis, not by the store").isEqualTo(reads);
            assertThat(fromRedis.labels()).containsEntry("it", "Rosso");
            assertThat(fromRedis.attributes()).containsEntry("hex", "#f00");

            a.admin().updateEntry("color", "R", fromRedis.values().withLabel("Scarlet"), fromRedis.version());
            await().atMost(Duration.ofSeconds(5)).until(() -> b.dictionaries().decode("color", "R")
                    .orElse("").equals("Scarlet"));

            a.admin().forTenant("acme").addEntry("color", NewEntry.of("G", "Green"));
            await().atMost(Duration.ofSeconds(5)).until(() -> b.dictionaries().forTenant("acme")
                    .decode("color", "G").isPresent());
        } finally {
            a.container().stop();
            b.container().stop();
        }
    }

    @Test
    void olderSnapshotIsNotPutBack() {
        RedisDictionaryCache cache = new RedisDictionaryCache(new StringRedisTemplate(connectionFactory),
                new LocalDictionaryCache(10, null), JSON, prefix, Duration.ofMinutes(5));
        CacheKey key = CacheKey.dictionary(null, "d");
        cache.evict(key, 10);
        // A node that read revision 9 before the write finishes its load now
        RedisDictionaryCache slowNode = new RedisDictionaryCache(new StringRedisTemplate(connectionFactory),
                new LocalDictionaryCache(10, null), JSON, prefix, Duration.ofMinutes(5));
        slowNode.get(key, k -> new DictionarySnapshot("d", null, null, 9, 0, List.of()));
        assertThat(new StringRedisTemplate(connectionFactory).opsForHash().get(cache.dataKey(key), "data"))
                .as("refused by the floor").isNull();

        cache.evictAllTenants(CacheKey.Kind.DICTIONARY, "d", 20);
        CacheKey tenantKey = CacheKey.dictionary("acme", "d");
        slowNode.get(tenantKey, k -> new DictionarySnapshot("d", null, "acme", 15, 30, List.of()));
        assertThat(new StringRedisTemplate(connectionFactory).opsForHash().get(cache.dataKey(tenantKey), "data"))
                .as("refused by the global floor").isNull();
    }
}
