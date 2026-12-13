package com.logicwarez.dictman.support;

import java.util.LinkedHashMap;
import java.util.Map;

import com.logicwarez.dictman.Dictionary;
import com.logicwarez.dictman.DictionaryNotFoundException;
import com.logicwarez.dictman.DictionarySnapshot;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.Mapping;
import com.logicwarez.dictman.MappingNotFoundException;
import com.logicwarez.dictman.MappingSnapshot;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryStore;

/**
 * Builds snapshots from the store: global rows merged with the tenant's overrides (the tenant's row replaces the
 * global one with the same code). Revisions are read before the rows, so a write in between leaves a snapshot with
 * newer data and an older revision: the eviction of that write removes it, never the opposite.
 */
public class SnapshotLoader {

    private final DictionaryStore store;

    public SnapshotLoader(DictionaryStore store) {
        this.store = store;
    }

    public DictionarySnapshot loadDictionary(CacheKey key) {
        String code = key.code();
        String tenant = key.tenant();
        Dictionary dictionary = store.findDictionary(code).orElseThrow(() -> new DictionaryNotFoundException(code));
        long tenantRevision = tenant == null ? 0 : store.tenantRevision(CacheKey.Kind.DICTIONARY, code, tenant);
        Map<String, Entry> merged = new LinkedHashMap<>();
        store.findEntries(code, null).forEach(e -> merged.put(e.code(), e));
        if (tenant != null) {
            store.findEntries(code, tenant).forEach(e -> merged.put(e.code(), e));
        }
        return new DictionarySnapshot(code, dictionary.parentDictionary(), tenant, dictionary.revision(),
                tenantRevision, merged.values());
    }

    public MappingSnapshot loadMapping(CacheKey key) {
        String code = key.code();
        String tenant = key.tenant();
        Mapping mapping = store.findMapping(code).orElseThrow(() -> new MappingNotFoundException(code));
        long tenantRevision = tenant == null ? 0 : store.tenantRevision(CacheKey.Kind.MAPPING, code, tenant);
        Map<String, String> merged = new LinkedHashMap<>(store.findMappingEntries(code, null));
        if (tenant != null) {
            merged.putAll(store.findMappingEntries(code, tenant));
        }
        return new MappingSnapshot(code, mapping.source(), mapping.target(), tenant, mapping.revision(),
                tenantRevision, merged);
    }
}
