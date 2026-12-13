package com.logicwarez.dictman.spi;

import java.util.Optional;

/**
 * Tenant of the current request or job, used by {@code Dictionaries} and {@code DictionaryAdmin} when no tenant is
 * given explicitly. The default resolves no tenant (global view).
 */
@FunctionalInterface
public interface TenantResolver {

    Optional<String> currentTenant();

    static TenantResolver none() {
        return Optional::empty;
    }
}
