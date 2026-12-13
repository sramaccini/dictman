package com.logicwarez.dictman.web;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Access on the Spring Security authorities of the current authentication (authz-library exposes the RBAC
 * permissions as authorities). Reads need an authenticated caller and, when set, the read permission; writes need
 * the write permission.
 */
public class AuthorityAccessPolicy implements DictmanAccessPolicy {

    private final String readPermission;
    private final String writePermission;

    public AuthorityAccessPolicy(String readPermission, String writePermission) {
        this.readPermission = readPermission;
        this.writePermission = writePermission;
    }

    @Override
    public boolean canRead(HttpServletRequest request) {
        Authentication auth = authentication();
        return auth != null && (readPermission == null || readPermission.isBlank() || has(auth, readPermission));
    }

    @Override
    public boolean canWrite(HttpServletRequest request) {
        Authentication auth = authentication();
        return auth != null && writePermission != null && !writePermission.isBlank() && has(auth, writePermission);
    }

    private static Authentication authentication() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal()) ? auth : null;
    }

    private static boolean has(Authentication auth, String permission) {
        for (GrantedAuthority authority : auth.getAuthorities()) {
            if (permission.equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}
