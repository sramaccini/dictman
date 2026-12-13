package com.logicwarez.dictman.demo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.redis.RedisDictionaryCache;
import com.logicwarez.dictman.redis.RedisInvalidationBus;
import com.logicwarez.dictman.spi.DictionaryCache;
import com.logicwarez.dictman.spi.InvalidationBus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The demo as configured in application.yml: PostgreSQL store, Redis cache and pub/sub invalidation chosen by the
 * auto-configuration. Without Docker it is skipped.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class DemoRedisTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4").withExposedPorts(6379);

    @Autowired
    DictionaryCache cache;

    @Autowired
    InvalidationBus bus;

    @Autowired
    Dictionaries dictionaries;

    @Test
    void redisProviderSelected() {
        assertThat(cache).isInstanceOf(RedisDictionaryCache.class);
        assertThat(bus).isInstanceOf(RedisInvalidationBus.class);
        assertThat(dictionaries.decode("province", "MI")).contains("Milano");
        assertThat(dictionaries.parent("province", "MI")).map(e -> e.label()).contains("Lombardia");
    }
}
