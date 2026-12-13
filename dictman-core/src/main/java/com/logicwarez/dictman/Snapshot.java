package com.logicwarez.dictman;

/**
 * Immutable unit of cache: a whole dictionary or a whole mapping, as seen by one tenant (or globally).
 * Revisions come from one shared sequence, so every write produces a value greater than all the previous ones.
 */
public sealed interface Snapshot permits DictionarySnapshot, MappingSnapshot {

    /** Dictionary or mapping code. */
    String code();

    /** Tenant of the view; {@code null}: global view. */
    String tenant();

    /** Revision of the global part when the snapshot was loaded. */
    long globalRevision();

    /** Revision of the tenant's overrides when the snapshot was loaded; 0 without overrides or tenant. */
    long tenantRevision();

    /** Effective revision: grows at every write on either part. */
    default long revision() {
        return Math.max(globalRevision(), tenantRevision());
    }
}
