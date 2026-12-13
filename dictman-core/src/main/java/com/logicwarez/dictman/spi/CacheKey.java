package com.logicwarez.dictman.spi;

/**
 * Key of a cached {@link com.logicwarez.dictman.Snapshot}.
 *
 * @param kind   dictionary or mapping
 * @param tenant tenant of the view; {@code null}: global view
 * @param code   dictionary or mapping code
 */
public record CacheKey(Kind kind, String tenant, String code) {

    public enum Kind { DICTIONARY, MAPPING }

    public static CacheKey dictionary(String tenant, String code) {
        return new CacheKey(Kind.DICTIONARY, tenant, code);
    }

    public static CacheKey mapping(String tenant, String code) {
        return new CacheKey(Kind.MAPPING, tenant, code);
    }
}
