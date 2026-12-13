package com.logicwarez.dictman;

/**
 * Published as a Spring application event after the commit of a write on a dictionary or a mapping.
 *
 * @param target   dictionary or mapping
 * @param code     dictionary or mapping code
 * @param tenant   tenant whose overrides changed; {@code null}: global write
 * @param revision new revision
 * @param change   what changed
 */
public record DictionaryChangedEvent(Target target, String code, String tenant, long revision, Change change) {

    public enum Target { DICTIONARY, MAPPING }

    public enum Change { CREATED, UPDATED, DELETED, ENTRIES_CHANGED }
}
