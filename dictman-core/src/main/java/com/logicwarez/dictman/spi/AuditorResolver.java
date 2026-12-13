package com.logicwarez.dictman.spi;

import java.util.Optional;

/** Who is writing, for the audit columns and the audit log. The default resolves nobody. */
@FunctionalInterface
public interface AuditorResolver {

    Optional<String> currentAuditor();

    static AuditorResolver none() {
        return Optional::empty;
    }
}
