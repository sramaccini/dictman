package com.logicwarez.dictman.jdbc;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.autoconfigure.DictmanProperties;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.spi.TenantResolver;
import com.logicwarez.dictman.support.CacheInvalidator;
import com.logicwarez.dictman.support.DefaultDictionaries;
import com.logicwarez.dictman.support.DefaultDictionaryAdmin;
import com.logicwarez.dictman.support.SnapshotLoader;
import com.logicwarez.dictman.support.TransactionRunner;
import com.logicwarez.dictman.testing.DictmanContractTest;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The dictman contract on a real PostgreSQL, in the {@code dictman} schema with the private migration history, plus
 * the LISTEN/NOTIFY invalidation between two nodes. Without Docker the test is skipped.
 */
@Testcontainers(disabledWithoutDocker = true)
class JdbcContractTest extends DictmanContractTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    private static DataSource dataSource;
    private static JdbcDictionaryStore store;
    private static TransactionRunner tx;

    private static synchronized void init() {
        if (dataSource != null) {
            return;
        }
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword());
        DictmanProperties.Flyway flyway = new DictmanProperties.Flyway(true, List.of("classpath:db/dictman/migration"),
                "dictman_schema_history");
        new DictmanSchemaMigrator(dataSource, flyway, "dictman").afterPropertiesSet();
        store = new JdbcDictionaryStore(new DictmanJdbc(JdbcClient.create(dataSource), "dictman"),
                JsonMapper.builder().build());
        tx = TransactionRunner.of(new DataSourceTransactionManager(dataSource));
    }

    @Override
    protected DictionaryStore store() {
        init();
        return store;
    }

    @Override
    protected TransactionRunner transactions() {
        init();
        return tx;
    }

    @Test
    void migrationsInTheirOwnSchemaAndHistory() {
        init();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        assertThat(jdbc.sql("SELECT version FROM dictman.dictman_schema_history WHERE success ORDER BY installed_rank")
                .query(String.class).list()).contains("1");
        assertThat(jdbc.sql("SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'"
                + " AND table_name = 'dictionary'").query(Integer.class).single()).isZero();
    }

    @Test
    void attributesAndLabelsRoundTrip() {
        String d = code("rich");
        admin.create(NewDictionary.of(d, "Rich"));
        admin.addEntry(d, new NewEntry("A", com.logicwarez.dictman.EntryValues.of("a").withLabel("it", "à")
                .withAttribute("color", "#ff0000").withAttribute("weight", 3)));
        Entry entry = dictionaries.entry(d, "A").orElseThrow();
        assertThat(entry.labels()).containsEntry("it", "à");
        assertThat(entry.attributes()).containsEntry("color", "#ff0000").containsEntry("weight", 3);
        assertThat(JdbcClient.create(dataSource).sql("SELECT count(*) FROM dictman.dictman_audit WHERE object_code = ?")
                .param(d + "/A").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void listenNotifyBetweenTwoNodes() {
        init();
        JsonMapper json = JsonMapper.builder().build();
        PostgresInvalidationBus busA = new PostgresInvalidationBus(dataSource, json, "dictman_invalidation_test");
        PostgresInvalidationBus busB = new PostgresInvalidationBus(dataSource, json, "dictman_invalidation_test");
        busA.start();
        busB.start();
        try {
            LocalDictionaryCache cacheA = new LocalDictionaryCache(100, null);
            LocalDictionaryCache cacheB = new LocalDictionaryCache(100, null);
            CacheInvalidator invA = new CacheInvalidator(cacheA, busA, store, "a");
            new CacheInvalidator(cacheB, busB, store, "b");
            var adminA = new DefaultDictionaryAdmin(store, invA, tx, TenantResolver.none(), true, Optional::empty,
                    e -> { }, java.time.Clock.systemUTC());
            Dictionaries readerB = new DefaultDictionaries(new SnapshotLoader(store), cacheB, TenantResolver.none(),
                    true, java.time.Clock.systemUTC(), false);

            String d = code("notify");
            adminA.create(NewDictionary.of(d, "Notify"));
            adminA.addEntry(d, NewEntry.of("A", "first"));
            await().atMost(Duration.ofSeconds(10)).until(() -> readerB.decode(d, "A").isPresent());
            Entry a = readerB.entry(d, "A").orElseThrow();
            adminA.updateEntry(d, "A", a.values().withLabel("second"), a.version());
            await().atMost(Duration.ofSeconds(10)).until(() -> readerB.decode(d, "A").orElse("").equals("second"));
        } finally {
            busA.stop();
            busB.stop();
        }
    }
}
