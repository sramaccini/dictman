package com.logicwarez.dictman.spi;

/**
 * Message sent to the other nodes after a committed write.
 *
 * @param origin   id of the node that wrote (its own messages can be ignored)
 * @param kind     dictionary or mapping
 * @param code     dictionary or mapping code
 * @param tenant   tenant whose overrides changed; {@code null}: a global write, every tenant's view is stale
 * @param revision new revision of the changed part
 */
public record Invalidation(String origin, CacheKey.Kind kind, String code, String tenant, long revision) {

    public boolean global() {
        return tenant == null;
    }
}
