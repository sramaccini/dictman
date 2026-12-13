package com.logicwarez.dictman.support;

import java.util.regex.Pattern;

import com.logicwarez.dictman.InvalidDefinitionException;
import com.logicwarez.dictman.spi.TenantResolver;

/**
 * Which tenant a facade works on: the one fixed by {@code forTenant}, or the resolver's. With tenants disabled
 * every call works on the global rows.
 */
final class TenantScope {

    private static final Pattern TENANT = Pattern.compile("^[A-Za-z0-9_.:-]{1,100}$");

    private final boolean enabled;
    private final TenantResolver resolver;
    private final boolean fixed;
    private final String tenant;

    private TenantScope(boolean enabled, TenantResolver resolver, boolean fixed, String tenant) {
        this.enabled = enabled;
        this.resolver = resolver;
        this.fixed = fixed;
        this.tenant = tenant;
    }

    static TenantScope resolving(boolean enabled, TenantResolver resolver) {
        return new TenantScope(enabled, resolver, false, null);
    }

    TenantScope fixedTo(String tenant) {
        if (tenant != null && !TENANT.matcher(tenant).matches()) {
            throw new InvalidDefinitionException("Invalid tenant: " + tenant);
        }
        return new TenantScope(enabled, resolver, true, tenant);
    }

    /** Current tenant, or null for the global rows. */
    String current() {
        if (!enabled) {
            return null;
        }
        if (fixed) {
            return tenant;
        }
        String resolved = resolver.currentTenant().filter(t -> !t.isBlank()).orElse(null);
        if (resolved != null && !TENANT.matcher(resolved).matches()) {
            throw new InvalidDefinitionException("Invalid tenant: " + resolved);
        }
        return resolved;
    }
}
