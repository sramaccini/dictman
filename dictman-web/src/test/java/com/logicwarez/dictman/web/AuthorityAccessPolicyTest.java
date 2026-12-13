package com.logicwarez.dictman.web;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorityAccessPolicyTest {

    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static void login(String... authorities) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("u",
                null, java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList()));
    }

    @Test
    void anonymousCallersCanDoNothing() {
        AuthorityAccessPolicy policy = new AuthorityAccessPolicy("", "dictman.admin");
        assertThat(policy.canRead(request)).isFalse();
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("k", "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        assertThat(policy.canRead(request)).isFalse();
        assertThat(policy.canWrite(request)).isFalse();
    }

    @Test
    void readOpenToAuthenticatedWriteNeedsThePermission() {
        AuthorityAccessPolicy policy = new AuthorityAccessPolicy("", "dictman.admin");
        login("orders.read");
        assertThat(policy.canRead(request)).isTrue();
        assertThat(policy.canWrite(request)).isFalse();
        login("dictman.admin");
        assertThat(policy.canWrite(request)).isTrue();
    }

    @Test
    void readPermissionWhenSet() {
        AuthorityAccessPolicy policy = new AuthorityAccessPolicy("dictman.read", "dictman.admin");
        login("orders.read");
        assertThat(policy.canRead(request)).isFalse();
        login("dictman.read");
        assertThat(policy.canRead(request)).isTrue();
    }
}
