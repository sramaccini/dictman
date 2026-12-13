package com.logicwarez.dictman.web;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.DictionaryAdmin;

/** Access checks, tenant selection and ETag handling shared by the controllers. */
public class WebSupport {

    private final Dictionaries dictionaries;
    private final DictionaryAdmin admin;
    private final DictmanAccessPolicy policy;
    private final String tenantHeader;

    public WebSupport(Dictionaries dictionaries, DictionaryAdmin admin, DictmanAccessPolicy policy,
                      String tenantHeader) {
        this.dictionaries = dictionaries;
        this.admin = admin;
        this.policy = policy;
        this.tenantHeader = tenantHeader == null || tenantHeader.isBlank() ? null : tenantHeader;
    }

    /** Reader for the request: the resolver's tenant, or the header's for callers allowed to write. */
    public Dictionaries reader(HttpServletRequest request) {
        if (!policy.canRead(request)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Reading dictionaries is not allowed");
        }
        TenantChoice choice = headerTenant(request);
        return choice.chosen() ? dictionaries.forTenant(choice.tenant()) : dictionaries;
    }

    public DictionaryAdmin writer(HttpServletRequest request) {
        if (!policy.canWrite(request)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Changing dictionaries is not allowed");
        }
        TenantChoice choice = headerTenant(request);
        return choice.chosen() ? admin.forTenant(choice.tenant()) : admin;
    }

    /** Admin facade for read-only calls (definitions, a tenant's own rows), after the read check. */
    public DictionaryAdmin readerAdmin(HttpServletRequest request) {
        if (!policy.canRead(request)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Reading dictionaries is not allowed");
        }
        TenantChoice choice = headerTenant(request);
        return choice.chosen() ? admin.forTenant(choice.tenant()) : admin;
    }

    /** @param tenant null with {@code chosen}: the global rows */
    private record TenantChoice(boolean chosen, String tenant) {
    }

    /**
     * Tenant chosen with the header. Only writers may choose it, so a reader cannot see another tenant's data by
     * changing a header; {@code -} selects the global rows.
     */
    private TenantChoice headerTenant(HttpServletRequest request) {
        String value = tenantHeader == null ? null : request.getHeader(tenantHeader);
        if (value == null || value.isBlank()) {
            return new TenantChoice(false, null);
        }
        if (!policy.canWrite(request)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only administrators can choose the tenant");
        }
        return new TenantChoice(true, value.equals("-") ? null : value);
    }

    public static String etag(long version) {
        return "\"" + version + "\"";
    }

    /** Version from If-Match ({@code "3"} or {@code W/"3"}); required on updates. */
    public static long expectedVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED, "If-Match header required");
        }
        String value = ifMatch.strip();
        if (value.startsWith("W/")) {
            value = value.substring(2);
        }
        value = value.replace("\"", "");
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid If-Match: " + ifMatch);
        }
    }
}
