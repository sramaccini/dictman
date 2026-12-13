package com.logicwarez.dictman.autoconfigure;

import java.time.Clock;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.DictionaryAdmin;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.cache.NoDictionaryCache;
import com.logicwarez.dictman.cache.SpringCacheDictionaryCache;
import com.logicwarez.dictman.spi.AuditorResolver;
import com.logicwarez.dictman.spi.DictionaryCache;
import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.spi.InvalidationBus;
import com.logicwarez.dictman.spi.TenantResolver;
import com.logicwarez.dictman.support.CacheInvalidator;
import com.logicwarez.dictman.support.DefaultDictionaries;
import com.logicwarez.dictman.support.DefaultDictionaryAdmin;
import com.logicwarez.dictman.support.SnapshotLoader;
import com.logicwarez.dictman.support.TransactionRunner;

import io.micrometer.core.instrument.binder.MeterBinder;

/**
 * Assembles dictman around the {@link DictionaryStore} provided by dictman-jdbc (or by the application): cache,
 * invalidation, {@link Dictionaries} and {@link DictionaryAdmin}. Every bean can be replaced by the application.
 * The distributed providers (dictman-cache-redis) register their cache and bus before this configuration.
 */
@AutoConfiguration(afterName = {
        "com.logicwarez.dictman.jdbc.DictmanJdbcAutoConfiguration",
        "com.logicwarez.dictman.redis.DictmanRedisAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration",
        "org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration",
        "org.springframework.boot.cache.autoconfigure.CacheAutoConfiguration"})
@ConditionalOnBean(DictionaryStore.class)
@EnableConfigurationProperties(DictmanProperties.class)
public class DictmanAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    DictionaryCache dictionaryCache(DictmanProperties properties, ObjectProvider<CacheManager> cacheManager) {
        DictmanProperties.Cache cache = properties.cache();
        return switch (cache.type()) {
            case NONE -> new NoDictionaryCache();
            case LOCAL -> new LocalDictionaryCache(cache.maxDictionaries(), cache.ttl());
            case SPRING -> {
                CacheManager manager = cacheManager.getIfAvailable();
                if (manager == null || manager.getCache(cache.spring().cacheName()) == null) {
                    throw new IllegalStateException("dictman.cache.type=spring needs a CacheManager with a cache named '"
                            + cache.spring().cacheName() + "'");
                }
                yield new SpringCacheDictionaryCache(manager.getCache(cache.spring().cacheName()));
            }
            case REDIS -> throw new IllegalStateException(
                    "dictman.cache.type=redis needs dictman-cache-redis on the classpath and a Redis connection");
        };
    }

    @Bean
    @ConditionalOnMissingBean
    InvalidationBus dictmanInvalidationBus(DictmanProperties properties) {
        DictmanProperties.InvalidationType type = properties.cache().invalidation();
        if (type == DictmanProperties.InvalidationType.REDIS || type == DictmanProperties.InvalidationType.POSTGRES) {
            throw new IllegalStateException("dictman.cache.invalidation=" + type.name().toLowerCase()
                    + " needs " + (type == DictmanProperties.InvalidationType.REDIS ? "dictman-cache-redis"
                    : "dictman-jdbc") + " on the classpath");
        }
        return InvalidationBus.none();
    }

    @Bean
    @ConditionalOnMissingBean
    TenantResolver dictmanTenantResolver() {
        return TenantResolver.none();
    }

    @Bean
    @ConditionalOnMissingBean
    AuditorResolver dictmanAuditorResolver() {
        return AuditorResolver.none();
    }

    @Bean
    @ConditionalOnMissingBean
    CacheInvalidator dictmanCacheInvalidator(DictionaryCache cache, InvalidationBus bus, DictionaryStore store) {
        return new CacheInvalidator(cache, bus, store, UUID.randomUUID().toString());
    }

    @Bean
    @ConditionalOnMissingBean
    Dictionaries dictionaries(DictionaryStore store, DictionaryCache cache, TenantResolver tenantResolver,
                              DictmanProperties properties) {
        return new DefaultDictionaries(new SnapshotLoader(store), cache, tenantResolver,
                properties.tenant().mode() == DictmanProperties.TenantMode.OVERLAY, Clock.systemDefaultZone(),
                properties.i18n().useRequestLocale());
    }

    @Bean
    @ConditionalOnMissingBean
    DictionaryAdmin dictionaryAdmin(DictionaryStore store, CacheInvalidator invalidator,
                                    ObjectProvider<PlatformTransactionManager> transactionManager,
                                    TenantResolver tenantResolver, AuditorResolver auditor,
                                    ApplicationEventPublisher events, DictmanProperties properties) {
        PlatformTransactionManager tm = transactionManager.getIfUnique();
        return new DefaultDictionaryAdmin(store, invalidator, tm == null ? TransactionRunner.none()
                : TransactionRunner.of(tm), tenantResolver,
                properties.tenant().mode() == DictmanProperties.TenantMode.OVERLAY, auditor, events::publishEvent,
                Clock.systemUTC());
    }

    @Bean
    @ConditionalOnMissingBean
    RevisionCheckScheduler dictmanRevisionCheckScheduler(CacheInvalidator invalidator, DictmanProperties properties) {
        boolean noCache = properties.cache().type() == DictmanProperties.CacheType.NONE;
        return new RevisionCheckScheduler(invalidator, noCache ? java.time.Duration.ZERO
                : properties.cache().revisionCheck());
    }

    /** Cache metrics, picked up by Spring Boot Actuator when it is present. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterBinder.class)
    static class Metrics {

        @Bean
        @ConditionalOnMissingBean
        DictmanCacheMetrics dictmanCacheMetrics(DictionaryCache cache) {
            return new DictmanCacheMetrics(cache);
        }
    }
}
