package com.logicwarez.dictman.jdbc;

import javax.sql.DataSource;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.logicwarez.dictman.autoconfigure.DictmanProperties;
import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.spi.InvalidationBus;

import tools.jackson.databind.json.JsonMapper;

/**
 * PostgreSQL store of dictman: migrations with their own Flyway history, {@link JdbcDictionaryStore} and, with
 * {@code dictman.cache.invalidation: postgres}, the LISTEN/NOTIFY bus. Runs before {@code DictmanAutoConfiguration},
 * which assembles the services around the store.
 */
@AutoConfiguration(after = DataSourceAutoConfiguration.class,
        beforeName = "com.logicwarez.dictman.autoconfigure.DictmanAutoConfiguration")
@ConditionalOnBean(DataSource.class)
@EnableConfigurationProperties(DictmanProperties.class)
public class DictmanJdbcAutoConfiguration {

    /** Private mapper: the application's Jackson customizations do not change the stored JSON. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Bean
    @ConditionalOnMissingBean
    DictmanSchemaMigrator dictmanSchemaMigrator(DataSource dataSource, DictmanProperties properties) {
        return new DictmanSchemaMigrator(dataSource, properties.flyway(), properties.schema());
    }

    @Bean
    @ConditionalOnMissingBean
    DictmanJdbc dictmanJdbc(DataSource dataSource, DictmanProperties properties) {
        return new DictmanJdbc(JdbcClient.create(dataSource), properties.schema());
    }

    /** Depends on the migrator, so the tables exist before the first read. */
    @Bean
    @ConditionalOnMissingBean(DictionaryStore.class)
    JdbcDictionaryStore dictionaryStore(DictmanJdbc jdbc, DictmanSchemaMigrator migrator) {
        return new JdbcDictionaryStore(jdbc, JSON);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.postgresql.PGConnection")
    @ConditionalOnProperty(name = "dictman.cache.invalidation", havingValue = "postgres")
    static class Notify {

        @Bean
        @ConditionalOnMissingBean(InvalidationBus.class)
        PostgresInvalidationBus dictmanInvalidationBus(DataSource dataSource, DictmanProperties properties) {
            String schema = properties.schema();
            String channel = "dictman_invalidation" + (schema == null || schema.isBlank() ? "" : "_" + schema);
            return new PostgresInvalidationBus(dataSource, JSON, channel);
        }
    }
}
