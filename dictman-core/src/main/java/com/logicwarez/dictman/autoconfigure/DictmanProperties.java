package com.logicwarez.dictman.autoconfigure;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration of dictman ({@code dictman.*}).
 *
 * @param schema PostgreSQL schema of the dictman tables (created by the migrations); empty: the connection's default
 *               schema. Changing it on an existing database does not move the data.
 * @param flyway migrations of the dictman schema, independent of the application's
 * @param tenant tenant overrides
 * @param i18n   default locale of the reads without an explicit locale
 * @param cache  cache provider and invalidation between nodes
 * @param web    REST API of dictman-web
 */
@ConfigurationProperties("dictman")
public record DictmanProperties(@DefaultValue("dictman") String schema, @DefaultValue Flyway flyway,
                                @DefaultValue Tenant tenant, @DefaultValue I18n i18n, @DefaultValue Cache cache,
                                @DefaultValue Web web) {

    /**
     * @param locations SQL scripts of the migrations
     * @param table     dedicated history table: the versions do not clash with the application's
     */
    public record Flyway(@DefaultValue("true") boolean enabled,
                         @DefaultValue("classpath:db/dictman/migration") List<String> locations,
                         @DefaultValue("dictman_schema_history") String table) {
    }

    /** @param mode {@code none}: global rows only; {@code overlay}: global entries with per-tenant overrides */
    public record Tenant(@DefaultValue("none") TenantMode mode) {
    }

    public enum TenantMode { NONE, OVERLAY }

    /**
     * @param useRequestLocale reads without a locale use Spring's {@code LocaleContextHolder}; off: the default label
     *                         (no surprises in batch jobs)
     */
    public record I18n(@DefaultValue("false") boolean useRequestLocale) {
    }

    /**
     * @param type            provider: {@code none}, {@code local} (Caffeine), {@code redis} (needs
     *                        dictman-cache-redis), {@code spring} (any {@code CacheManager})
     * @param ttl             safety net: a snapshot is reloaded at least this often
     * @param maxDictionaries snapshots held in memory (local cache and near cache)
     * @param invalidation    transport of the invalidation messages between nodes
     * @param revisionCheck   interval of the comparison of the cached revisions with the database; 0: off
     */
    public record Cache(@DefaultValue("local") CacheType type, @DefaultValue("1h") Duration ttl,
                        @DefaultValue("1000") long maxDictionaries,
                        @DefaultValue("auto") InvalidationType invalidation,
                        @DefaultValue("1m") Duration revisionCheck, @DefaultValue Redis redis,
                        @DefaultValue Spring spring) {
    }

    public enum CacheType { NONE, LOCAL, REDIS, SPRING }

    /** {@code auto}: Redis pub/sub with the redis cache, none otherwise. */
    public enum InvalidationType { NONE, REDIS, POSTGRES, AUTO }

    public record Redis(@DefaultValue("dictman:") String keyPrefix,
                        @DefaultValue("dictman:invalidation") String channel) {
    }

    /** @param cacheName name of the Spring cache that holds the snapshots */
    public record Spring(@DefaultValue("dictman") String cacheName) {
    }

    /**
     * @param enabled         exposes the REST API (dictman-web on the classpath)
     * @param basePath        dictionaries API
     * @param mappingsPath    mappings API
     * @param tenantHeader    header that selects the tenant (only for callers with the write permission); empty: the
     *                        tenant comes only from the {@code TenantResolver}
     * @param readPermission  permission needed to read; empty: open to authenticated callers
     * @param writePermission permission needed to write
     */
    public record Web(@DefaultValue("false") boolean enabled,
                      @DefaultValue("/api/v1/dictionaries") String basePath,
                      @DefaultValue("/api/v1/mappings") String mappingsPath,
                      @DefaultValue("") String tenantHeader,
                      @DefaultValue("") String readPermission,
                      @DefaultValue("dictman.admin") String writePermission) {
    }
}
