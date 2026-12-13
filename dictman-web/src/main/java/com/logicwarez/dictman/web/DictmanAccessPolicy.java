package com.logicwarez.dictman.web;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Who may read and write through the REST API. The default uses the Spring Security authorities
 * ({@code dictman.web.read-permission}, {@code dictman.web.write-permission}); without Spring Security it allows
 * reads and refuses writes, until the application declares its own bean.
 */
public interface DictmanAccessPolicy {

    boolean canRead(HttpServletRequest request);

    boolean canWrite(HttpServletRequest request);

    /** Without Spring Security: reads open, writes closed. */
    static DictmanAccessPolicy readOnly() {
        return new DictmanAccessPolicy() {
            @Override
            public boolean canRead(HttpServletRequest request) {
                return true;
            }

            @Override
            public boolean canWrite(HttpServletRequest request) {
                return false;
            }
        };
    }
}
