package com.logicwarez.dictman.testing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;

import com.logicwarez.dictman.Dictionary;
import com.logicwarez.dictman.DictionaryNotFoundException;
import com.logicwarez.dictman.DictionaryUpdate;
import com.logicwarez.dictman.DuplicateCodeException;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.EntryNotFoundException;
import com.logicwarez.dictman.EntryValues;
import com.logicwarez.dictman.Mapping;
import com.logicwarez.dictman.MappingNotFoundException;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.NewMapping;
import com.logicwarez.dictman.VersionConflictException;
import com.logicwarez.dictman.spi.AuditRecord;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryStore;

/** {@link DictionaryStore} in memory, without transactions: for the tests of the services and of the cache. */
public class InMemoryDictionaryStore implements DictionaryStore {

    private final AtomicLong sequence = new AtomicLong();
    private final Map<String, Dictionary> dictionaries = new TreeMap<>();
    private final Map<String, Mapping> mappings = new TreeMap<>();
    /** dictionary → tenant ("" = global) → code → entry */
    private final Map<String, Map<String, Map<String, Entry>>> entries = new HashMap<>();
    /** mapping → tenant → source → target */
    private final Map<String, Map<String, Map<String, String>>> pairs = new HashMap<>();
    private final Map<String, Long> tenantRevisions = new HashMap<>();
    private final List<AuditRecord> audit = new ArrayList<>();
    /** Counts the snapshot loads (one findEntries per global part), to observe the cache. */
    private final AtomicLong entryReads = new AtomicLong();

    private static String t(String tenant) {
        return tenant == null ? "" : tenant;
    }

    public synchronized List<AuditRecord> auditLog() {
        return List.copyOf(audit);
    }

    public long entryReads() {
        return entryReads.get();
    }

    @Override
    public long nextRevision() {
        return sequence.incrementAndGet();
    }

    @Override
    public synchronized Optional<Dictionary> findDictionary(String code) {
        return Optional.ofNullable(dictionaries.get(code));
    }

    @Override
    public synchronized List<Dictionary> findDictionaries() {
        return List.copyOf(dictionaries.values());
    }

    @Override
    public synchronized Dictionary insertDictionary(NewDictionary d, long revision, Instant now, String user) {
        if (dictionaries.containsKey(d.code())) {
            throw new DuplicateCodeException("dictionary " + d.code());
        }
        Dictionary created = new Dictionary(d.code(), d.name(), d.description(), d.parentDictionary(), revision, 0,
                now, user, now, user);
        dictionaries.put(d.code(), created);
        return created;
    }

    @Override
    public synchronized Dictionary updateDictionary(String code, DictionaryUpdate u, long expectedVersion, Instant now,
                                                    String user) {
        Dictionary current = findDictionary(code).orElseThrow(() -> new DictionaryNotFoundException(code));
        if (current.version() != expectedVersion) {
            throw new VersionConflictException("dictionary " + code, expectedVersion, current.version());
        }
        Dictionary updated = new Dictionary(code, u.name(), u.description(), u.parentDictionary(), current.revision(),
                current.version() + 1, current.createdAt(), current.createdBy(), now, user);
        dictionaries.put(code, updated);
        return updated;
    }

    @Override
    public synchronized void deleteDictionary(String code) {
        dictionaries.remove(code);
        entries.remove(code);
        tenantRevisions.keySet().removeIf(k -> k.startsWith("DICTIONARY|" + code + "|"));
    }

    @Override
    public synchronized boolean anyEntryWithParent(String dictionary) {
        return entries.getOrDefault(dictionary, Map.of()).values().stream()
                .flatMap(m -> m.values().stream()).anyMatch(e -> e.parentCode() != null);
    }

    @Override
    public synchronized boolean hasChildDictionaries(String dictionary) {
        return dictionaries.values().stream().anyMatch(d -> dictionary.equals(d.parentDictionary()));
    }

    @Override
    public synchronized boolean usedByMappings(String dictionary) {
        return mappings.values().stream().anyMatch(m -> m.source().equals(dictionary) || m.target().equals(dictionary));
    }

    @Override
    public synchronized List<Entry> findEntries(String dictionary, String tenant) {
        if (tenant == null) {
            entryReads.incrementAndGet();
        }
        return List.copyOf(entries.getOrDefault(dictionary, Map.of()).getOrDefault(t(tenant), Map.of()).values());
    }

    @Override
    public synchronized Optional<Entry> findEntry(String dictionary, String tenant, String code) {
        return Optional.ofNullable(entries.getOrDefault(dictionary, Map.of()).getOrDefault(t(tenant), Map.of())
                .get(code));
    }

    private Map<String, Entry> rows(String dictionary, String tenant) {
        return entries.computeIfAbsent(dictionary, k -> new HashMap<>()).computeIfAbsent(t(tenant),
                k -> new LinkedHashMap<>());
    }

    @Override
    public synchronized Entry insertEntry(String dictionary, String tenant, NewEntry e, Instant now, String user) {
        Map<String, Entry> rows = rows(dictionary, tenant);
        if (rows.containsKey(e.code())) {
            throw new DuplicateCodeException("entry " + dictionary + "/" + e.code());
        }
        Entry entry = toEntry(e.code(), tenant, e.values(), 0);
        rows.put(e.code(), entry);
        return entry;
    }

    @Override
    public synchronized Entry updateEntry(String dictionary, String tenant, String code, EntryValues values,
                                          long expectedVersion, Instant now, String user) {
        Map<String, Entry> rows = rows(dictionary, tenant);
        Entry current = rows.get(code);
        if (current == null) {
            throw new EntryNotFoundException(dictionary, code);
        }
        if (current.version() != expectedVersion) {
            throw new VersionConflictException("entry " + dictionary + "/" + code, expectedVersion, current.version());
        }
        Entry updated = toEntry(code, tenant, values, current.version() + 1);
        rows.put(code, updated);
        return updated;
    }

    private static Entry toEntry(String code, String tenant, EntryValues v, long version) {
        return new Entry(code, tenant, v.label(), v.labels(), v.parentCode(), v.attributes(), v.sortOrder(),
                v.active(), v.validFrom(), v.validTo(), version);
    }

    @Override
    public synchronized boolean deleteEntry(String dictionary, String tenant, String code) {
        return rows(dictionary, tenant).remove(code) != null;
    }

    @Override
    public synchronized boolean hasChildren(String dictionary, String code) {
        for (Dictionary d : dictionaries.values()) {
            boolean childrenHere = d.parentDictionary() == null ? d.code().equals(dictionary)
                    : d.parentDictionary().equals(dictionary);
            if (childrenHere && entries.getOrDefault(d.code(), Map.of()).values().stream()
                    .flatMap(m -> m.values().stream()).anyMatch(e -> code.equals(e.parentCode()))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public synchronized boolean isMapped(String dictionary, String code) {
        for (Mapping m : mappings.values()) {
            for (Map<String, String> p : pairs.getOrDefault(m.code(), Map.of()).values()) {
                if (m.source().equals(dictionary) && p.containsKey(code)
                        || m.target().equals(dictionary) && p.containsValue(code)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public synchronized Optional<Mapping> findMapping(String code) {
        return Optional.ofNullable(mappings.get(code));
    }

    @Override
    public synchronized List<Mapping> findMappings() {
        return List.copyOf(mappings.values());
    }

    @Override
    public synchronized Mapping insertMapping(NewMapping m, long revision, Instant now, String user) {
        if (mappings.containsKey(m.code())) {
            throw new DuplicateCodeException("mapping " + m.code());
        }
        Mapping created = new Mapping(m.code(), m.source(), m.target(), m.description(), revision, 0, now, user, now,
                user);
        mappings.put(m.code(), created);
        return created;
    }

    @Override
    public synchronized void deleteMapping(String code) {
        mappings.remove(code);
        pairs.remove(code);
        tenantRevisions.keySet().removeIf(k -> k.startsWith("MAPPING|" + code + "|"));
    }

    @Override
    public synchronized Map<String, String> findMappingEntries(String mapping, String tenant) {
        return Map.copyOf(pairs.getOrDefault(mapping, Map.of()).getOrDefault(t(tenant), Map.of()));
    }

    @Override
    public synchronized void putMappingEntry(String mapping, String tenant, String source, String target) {
        pairs.computeIfAbsent(mapping, k -> new HashMap<>()).computeIfAbsent(t(tenant), k -> new TreeMap<>())
                .put(source, target);
    }

    @Override
    public synchronized boolean removeMappingEntry(String mapping, String tenant, String source) {
        return pairs.getOrDefault(mapping, Map.of()).getOrDefault(t(tenant), new HashMap<>()).remove(source) != null;
    }

    @Override
    public synchronized long tenantRevision(CacheKey.Kind kind, String code, String tenant) {
        return tenantRevisions.getOrDefault(kind + "|" + code + "|" + tenant, 0L);
    }

    @Override
    public synchronized void setRevision(CacheKey.Kind kind, String code, String tenant, long revision) {
        if (tenant != null) {
            tenantRevisions.put(kind + "|" + code + "|" + tenant, revision);
        } else if (kind == CacheKey.Kind.DICTIONARY) {
            Dictionary d = dictionaries.get(code);
            dictionaries.put(code, new Dictionary(d.code(), d.name(), d.description(), d.parentDictionary(), revision,
                    d.version(), d.createdAt(), d.createdBy(), d.updatedAt(), d.updatedBy()));
        } else {
            Mapping m = mappings.get(code);
            if (m == null) {
                throw new MappingNotFoundException(code);
            }
            mappings.put(code, new Mapping(m.code(), m.source(), m.target(), m.description(), revision, m.version(),
                    m.createdAt(), m.createdBy(), m.updatedAt(), m.updatedBy()));
        }
    }

    @Override
    public synchronized void audit(AuditRecord record) {
        audit.add(record);
    }
}
