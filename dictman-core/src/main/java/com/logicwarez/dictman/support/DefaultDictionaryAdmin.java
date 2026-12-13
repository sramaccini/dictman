package com.logicwarez.dictman.support;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import com.logicwarez.dictman.Dictionary;
import com.logicwarez.dictman.DictionaryAdmin;
import com.logicwarez.dictman.DictionaryChangedEvent;
import com.logicwarez.dictman.DictionaryChangedEvent.Change;
import com.logicwarez.dictman.DictionaryChangedEvent.Target;
import com.logicwarez.dictman.DictionaryNotFoundException;
import com.logicwarez.dictman.DictionarySnapshot;
import com.logicwarez.dictman.DictionaryUpdate;
import com.logicwarez.dictman.DuplicateCodeException;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.EntryInUseException;
import com.logicwarez.dictman.EntryNotFoundException;
import com.logicwarez.dictman.EntryValues;
import com.logicwarez.dictman.HierarchyCycleException;
import com.logicwarez.dictman.ImportMode;
import com.logicwarez.dictman.ImportResult;
import com.logicwarez.dictman.InvalidDefinitionException;
import com.logicwarez.dictman.Mapping;
import com.logicwarez.dictman.MappingNotFoundException;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.NewMapping;
import com.logicwarez.dictman.spi.AuditRecord;
import com.logicwarez.dictman.spi.AuditorResolver;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.spi.TenantResolver;

/**
 * {@link DictionaryAdmin} over a {@link DictionaryStore}: validates, checks the integrity rules (parents, cycles,
 * references), writes, takes a new revision and, after the commit, invalidates the caches and publishes a
 * {@link DictionaryChangedEvent}. Definitions (dictionaries, mappings) are always global, whatever the tenant.
 */
public class DefaultDictionaryAdmin implements DictionaryAdmin {

    private final DictionaryStore store;
    private final SnapshotLoader loader;
    private final CacheInvalidator invalidator;
    private final TransactionRunner tx;
    private final TenantScope scope;
    private final AuditorResolver auditor;
    private final Consumer<Object> events;
    private final Clock clock;

    public DefaultDictionaryAdmin(DictionaryStore store, CacheInvalidator invalidator, TransactionRunner tx,
                                  TenantResolver tenantResolver, boolean tenantsEnabled, AuditorResolver auditor,
                                  Consumer<Object> events, Clock clock) {
        this(store, invalidator, tx, TenantScope.resolving(tenantsEnabled, tenantResolver), auditor, events, clock);
    }

    private DefaultDictionaryAdmin(DictionaryStore store, CacheInvalidator invalidator, TransactionRunner tx,
                                   TenantScope scope, AuditorResolver auditor, Consumer<Object> events, Clock clock) {
        this.store = store;
        this.loader = new SnapshotLoader(store);
        this.invalidator = invalidator;
        this.tx = tx;
        this.scope = scope;
        this.auditor = auditor;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public DictionaryAdmin forTenant(String tenant) {
        return new DefaultDictionaryAdmin(store, invalidator, tx, scope.fixedTo(tenant), auditor, events, clock);
    }

    // --- Dictionaries ---

    @Override
    public List<Dictionary> dictionaries() {
        return store.findDictionaries();
    }

    @Override
    public Optional<Dictionary> dictionary(String code) {
        return store.findDictionary(code);
    }

    @Override
    public Dictionary create(NewDictionary d) {
        Validation.definitionCode("dictionary", d.code());
        Validation.name(d.name());
        Validation.description(d.description());
        return tx.inTransaction(() -> {
            if (store.findDictionary(d.code()).isPresent()) {
                throw new DuplicateCodeException("dictionary " + d.code());
            }
            if (d.parentDictionary() != null) {
                requireDictionary(d.parentDictionary());
            }
            long revision = store.nextRevision();
            Dictionary created = store.insertDictionary(d, revision, now(), user());
            audit(null, "dictionary", d.code(), "create", detail("name", d.name(), "parentDictionary",
                    d.parentDictionary()));
            changed(Target.DICTIONARY, d.code(), null, revision, Change.CREATED);
            return created;
        });
    }

    @Override
    public Dictionary update(String code, DictionaryUpdate u, long expectedVersion) {
        Validation.name(u.name());
        Validation.description(u.description());
        return tx.inTransaction(() -> {
            Dictionary current = requireDictionary(code);
            if (!Objects.equals(current.parentDictionary(), u.parentDictionary())) {
                if (u.parentDictionary() != null) {
                    checkDictionaryChain(code, u.parentDictionary());
                }
                if (store.anyEntryWithParent(code)) {
                    throw new EntryInUseException("The parent dictionary of " + code
                            + " cannot change while its entries have parent codes");
                }
            }
            store.updateDictionary(code, u, expectedVersion, now(), user());
            long revision = bump(CacheKey.Kind.DICTIONARY, code, null);
            audit(null, "dictionary", code, "update", detail("name", u.name(), "parentDictionary",
                    u.parentDictionary()));
            changed(Target.DICTIONARY, code, null, revision, Change.UPDATED);
            return store.findDictionary(code).orElseThrow();
        });
    }

    private void checkDictionaryChain(String code, String newParent) {
        Set<String> seen = new HashSet<>();
        String current = newParent;
        while (current != null) {
            if (current.equals(code)) {
                throw new HierarchyCycleException("Dictionary " + code + " would be an ancestor of itself");
            }
            if (!seen.add(current)) {
                return;
            }
            current = requireDictionary(current).parentDictionary();
        }
    }

    @Override
    public void delete(String code) {
        tx.inTransaction(() -> {
            requireDictionary(code);
            if (store.usedByMappings(code)) {
                throw new EntryInUseException("Dictionary " + code + " is used by a mapping");
            }
            if (store.hasChildDictionaries(code)) {
                throw new EntryInUseException("Dictionary " + code + " is the parent dictionary of another one");
            }
            store.deleteDictionary(code);
            long revision = store.nextRevision();
            audit(null, "dictionary", code, "delete", Map.of());
            changed(Target.DICTIONARY, code, null, revision, Change.DELETED);
            return null;
        });
    }

    // --- Mappings ---

    @Override
    public List<Mapping> mappings() {
        return store.findMappings();
    }

    @Override
    public Optional<Mapping> mapping(String code) {
        return store.findMapping(code);
    }

    @Override
    public Mapping createMapping(NewMapping m) {
        Validation.definitionCode("mapping", m.code());
        Validation.description(m.description());
        if (Objects.equals(m.source(), m.target())) {
            throw new InvalidDefinitionException("Source and target of a mapping must be different dictionaries");
        }
        return tx.inTransaction(() -> {
            if (store.findMapping(m.code()).isPresent()) {
                throw new DuplicateCodeException("mapping " + m.code());
            }
            requireDictionary(m.source());
            requireDictionary(m.target());
            long revision = store.nextRevision();
            Mapping created = store.insertMapping(m, revision, now(), user());
            audit(null, "mapping", m.code(), "create", detail("source", m.source(), "target", m.target()));
            changed(Target.MAPPING, m.code(), null, revision, Change.CREATED);
            return created;
        });
    }

    @Override
    public void deleteMapping(String code) {
        tx.inTransaction(() -> {
            requireMapping(code);
            store.deleteMapping(code);
            long revision = store.nextRevision();
            audit(null, "mapping", code, "delete", Map.of());
            changed(Target.MAPPING, code, null, revision, Change.DELETED);
            return null;
        });
    }

    // --- Entries ---

    @Override
    public List<Entry> ownEntries(String dictionary) {
        String tenant = scope.current();
        requireDictionary(dictionary);
        return store.findEntries(dictionary, tenant);
    }

    @Override
    public Entry addEntry(String dictionary, NewEntry entry) {
        Validation.entryCode(entry.code());
        Validation.values(entry.values());
        String tenant = scope.current();
        return tx.inTransaction(() -> {
            Dictionary d = requireDictionary(dictionary);
            if (store.findEntry(dictionary, tenant, entry.code()).isPresent()) {
                throw new DuplicateCodeException("entry " + dictionary + "/" + entry.code()
                        + (tenant == null ? "" : " for tenant " + tenant));
            }
            new Hierarchy(d, tenant).check(entry.code(), entry.values().parentCode());
            Entry added = store.insertEntry(dictionary, tenant, entry, now(), user());
            entriesChanged(dictionary, tenant, entry.code(), "create", entry.values());
            return added;
        });
    }

    @Override
    public Entry updateEntry(String dictionary, String code, EntryValues values, long expectedVersion) {
        Validation.values(values);
        String tenant = scope.current();
        return tx.inTransaction(() -> {
            Dictionary d = requireDictionary(dictionary);
            store.findEntry(dictionary, tenant, code).orElseThrow(() -> new EntryNotFoundException(dictionary, code));
            new Hierarchy(d, tenant).check(code, values.parentCode());
            Entry updated = store.updateEntry(dictionary, tenant, code, values, expectedVersion, now(), user());
            entriesChanged(dictionary, tenant, code, "update", values);
            return updated;
        });
    }

    @Override
    public void deleteEntry(String dictionary, String code) {
        String tenant = scope.current();
        tx.inTransaction(() -> {
            requireDictionary(dictionary);
            store.findEntry(dictionary, tenant, code).orElseThrow(() -> new EntryNotFoundException(dictionary, code));
            checkCanDisappear(dictionary, tenant, code);
            store.deleteEntry(dictionary, tenant, code);
            entriesChanged(dictionary, tenant, code, "delete", null);
            return null;
        });
    }

    /** Deleting the row makes the code disappear (no global row behind a tenant's): it must be unused. */
    private void checkCanDisappear(String dictionary, String tenant, String code) {
        boolean globalBehind = tenant != null && store.findEntry(dictionary, null, code).isPresent();
        if (globalBehind) {
            return;
        }
        if (store.hasChildren(dictionary, code)) {
            throw new EntryInUseException("Entry " + dictionary + "/" + code + " has child entries");
        }
        if (store.isMapped(dictionary, code)) {
            throw new EntryInUseException("Entry " + dictionary + "/" + code + " is used by a mapping");
        }
    }

    @Override
    public ImportResult importEntries(String dictionary, List<NewEntry> entries, ImportMode mode) {
        Set<String> codes = new HashSet<>();
        for (NewEntry e : entries) {
            Validation.entryCode(e.code());
            Validation.values(e.values());
            if (!codes.add(e.code())) {
                throw new InvalidDefinitionException("Duplicate code in the import: " + e.code());
            }
        }
        String tenant = scope.current();
        return tx.inTransaction(() -> {
            Dictionary d = requireDictionary(dictionary);
            Hierarchy hierarchy = new Hierarchy(d, tenant);
            Map<String, Entry> own = new LinkedHashMap<>();
            store.findEntries(dictionary, tenant).forEach(e -> own.put(e.code(), e));
            int inserted = 0;
            int updated = 0;
            int unchanged = 0;
            Instant now = now();
            String user = user();
            for (NewEntry e : parentsFirst(entries, d.parentDictionary() == null)) {
                hierarchy.check(e.code(), e.values().parentCode());
                Entry existing = own.get(e.code());
                if (existing == null) {
                    store.insertEntry(dictionary, tenant, e, now, user);
                    inserted++;
                } else if (existing.values().equals(e.values())) {
                    unchanged++;
                } else {
                    store.updateEntry(dictionary, tenant, e.code(), e.values(), existing.version(), now, user);
                    updated++;
                }
                hierarchy.record(e.code(), e.values().parentCode());
            }
            int deleted = 0;
            if (mode == ImportMode.REPLACE) {
                deleted = deleteMissing(dictionary, tenant, own.keySet().stream().filter(c -> !codes.contains(c))
                        .toList());
            }
            ImportResult result = new ImportResult(inserted, updated, deleted, unchanged);
            if (inserted + updated + deleted > 0) {
                long revision = bump(CacheKey.Kind.DICTIONARY, dictionary, tenant);
                audit(tenant, "entry", dictionary, "import", detail("mode", mode.name(), "inserted", inserted,
                        "updated", updated, "deleted", deleted));
                changed(Target.DICTIONARY, dictionary, tenant, revision, Change.ENTRIES_CHANGED);
            }
            return result;
        });
    }

    /** Deletes children before parents; whatever is still referenced at the end makes the import fail. */
    private int deleteMissing(String dictionary, String tenant, List<String> missing) {
        List<String> pending = new ArrayList<>(missing);
        int deleted = 0;
        boolean progress = true;
        while (!pending.isEmpty() && progress) {
            progress = false;
            for (var it = pending.iterator(); it.hasNext(); ) {
                String code = it.next();
                boolean globalBehind = tenant != null && store.findEntry(dictionary, null, code).isPresent();
                if (globalBehind || (!store.hasChildren(dictionary, code) && !store.isMapped(dictionary, code))) {
                    store.deleteEntry(dictionary, tenant, code);
                    it.remove();
                    deleted++;
                    progress = true;
                }
            }
        }
        if (!pending.isEmpty()) {
            throw new EntryInUseException("Entries of " + dictionary + " not in the import but still in use: "
                    + pending);
        }
        return deleted;
    }

    /** Within one dictionary, an entry comes after its parent when both are in the list. */
    private static List<NewEntry> parentsFirst(List<NewEntry> entries, boolean sameDictionary) {
        if (!sameDictionary) {
            return entries;
        }
        Map<String, NewEntry> remaining = new LinkedHashMap<>();
        entries.forEach(e -> remaining.put(e.code(), e));
        List<NewEntry> ordered = new ArrayList<>(entries.size());
        Set<String> done = new HashSet<>();
        boolean progress = true;
        while (!remaining.isEmpty() && progress) {
            progress = false;
            for (var it = remaining.values().iterator(); it.hasNext(); ) {
                NewEntry e = it.next();
                String parent = e.values().parentCode();
                if (parent == null || done.contains(parent) || !remaining.containsKey(parent)) {
                    ordered.add(e);
                    done.add(e.code());
                    it.remove();
                    progress = true;
                }
            }
        }
        ordered.addAll(remaining.values()); // a cycle in the list: the hierarchy check rejects it
        return ordered;
    }

    // --- Mapping entries ---

    @Override
    public Map<String, String> ownMappingEntries(String mapping) {
        String tenant = scope.current();
        requireMapping(mapping);
        return store.findMappingEntries(mapping, tenant);
    }

    @Override
    public void putMappingEntry(String mapping, String sourceCode, String targetCode) {
        String tenant = scope.current();
        tx.inTransaction(() -> {
            Mapping m = requireMapping(mapping);
            MappingCodes codes = new MappingCodes(m, tenant);
            codes.check(sourceCode, targetCode);
            store.putMappingEntry(mapping, tenant, sourceCode, targetCode);
            mappingChanged(mapping, tenant, sourceCode, "update", detail("target", targetCode));
            return null;
        });
    }

    @Override
    public boolean removeMappingEntry(String mapping, String sourceCode) {
        String tenant = scope.current();
        return tx.inTransaction(() -> {
            requireMapping(mapping);
            boolean removed = store.removeMappingEntry(mapping, tenant, sourceCode);
            if (removed) {
                mappingChanged(mapping, tenant, sourceCode, "delete", Map.of());
            }
            return removed;
        });
    }

    @Override
    public ImportResult importMappingEntries(String mapping, Map<String, String> pairs, ImportMode mode) {
        String tenant = scope.current();
        return tx.inTransaction(() -> {
            Mapping m = requireMapping(mapping);
            MappingCodes codes = new MappingCodes(m, tenant);
            pairs.forEach(codes::check);
            Map<String, String> own = store.findMappingEntries(mapping, tenant);
            int inserted = 0;
            int updated = 0;
            int unchanged = 0;
            int deleted = 0;
            for (Map.Entry<String, String> p : pairs.entrySet()) {
                String existing = own.get(p.getKey());
                if (p.getValue().equals(existing)) {
                    unchanged++;
                    continue;
                }
                store.putMappingEntry(mapping, tenant, p.getKey(), p.getValue());
                if (existing == null) {
                    inserted++;
                } else {
                    updated++;
                }
            }
            if (mode == ImportMode.REPLACE) {
                for (String source : own.keySet()) {
                    if (!pairs.containsKey(source) && store.removeMappingEntry(mapping, tenant, source)) {
                        deleted++;
                    }
                }
            }
            if (inserted + updated + deleted > 0) {
                long revision = bump(CacheKey.Kind.MAPPING, mapping, tenant);
                audit(tenant, "mapping_entry", mapping, "import", detail("mode", mode.name(), "inserted", inserted,
                        "updated", updated, "deleted", deleted));
                changed(Target.MAPPING, mapping, tenant, revision, Change.ENTRIES_CHANGED);
            }
            return new ImportResult(inserted, updated, deleted, unchanged);
        });
    }

    /** Codes of the source and target dictionaries as the tenant sees them. */
    private final class MappingCodes {

        private final Mapping mapping;
        private final DictionarySnapshot source;
        private final DictionarySnapshot target;

        MappingCodes(Mapping mapping, String tenant) {
            this.mapping = mapping;
            this.source = loader.loadDictionary(CacheKey.dictionary(tenant, mapping.source()));
            this.target = loader.loadDictionary(CacheKey.dictionary(tenant, mapping.target()));
        }

        void check(String sourceCode, String targetCode) {
            if (sourceCode == null || source.entry(sourceCode).isEmpty()) {
                throw new InvalidDefinitionException("Source code '" + sourceCode + "' not in " + mapping.source());
            }
            if (targetCode == null || target.entry(targetCode).isEmpty()) {
                throw new InvalidDefinitionException("Target code '" + targetCode + "' not in " + mapping.target());
            }
        }
    }

    // --- Hierarchy checks ---

    /** Parent codes visible to the tenant and, within one dictionary, the parent of each code to detect cycles. */
    private final class Hierarchy {

        private final boolean sameDictionary;
        private final String parentDictionary;
        private final String tenant;
        private final Set<String> parentCodes = new HashSet<>();
        private final Map<String, String> parentOf = new HashMap<>();
        /** Codes recorded before the view was loaded (imports of entries without parent). */
        private final Map<String, String> recorded = new LinkedHashMap<>();
        private boolean loaded;

        Hierarchy(Dictionary d, String tenant) {
            this.sameDictionary = d.parentDictionary() == null;
            this.parentDictionary = sameDictionary ? d.code() : d.parentDictionary();
            this.tenant = tenant;
        }

        /** Loaded on the first entry with a parent: writes without parents do not read the dictionary. */
        private void load() {
            if (loaded) {
                return;
            }
            loaded = true;
            DictionarySnapshot view = loader.loadDictionary(CacheKey.dictionary(tenant, parentDictionary));
            for (Entry e : view.entries()) {
                parentCodes.add(e.code());
                if (sameDictionary && e.parentCode() != null) {
                    parentOf.put(e.code(), e.parentCode());
                }
            }
            recorded.forEach(this::apply);
        }

        void check(String code, String parentCode) {
            if (parentCode == null) {
                return;
            }
            load();
            if (!parentCodes.contains(parentCode)) {
                throw new InvalidDefinitionException("Parent '" + parentCode + "' not found in " + parentDictionary);
            }
            if (sameDictionary) {
                Set<String> seen = new LinkedHashSet<>();
                String current = parentCode;
                while (current != null && seen.add(current)) {
                    if (current.equals(code)) {
                        throw new HierarchyCycleException("Entry " + code + " would be an ancestor of itself");
                    }
                    current = parentOf.get(current);
                }
            }
        }

        void record(String code, String parentCode) {
            if (!loaded) {
                if (sameDictionary) {
                    recorded.put(code, parentCode);
                }
                return;
            }
            apply(code, parentCode);
        }

        private void apply(String code, String parentCode) {
            if (sameDictionary) {
                parentCodes.add(code);
                if (parentCode == null) {
                    parentOf.remove(code);
                } else {
                    parentOf.put(code, parentCode);
                }
            }
        }
    }

    // --- Helpers ---

    private Dictionary requireDictionary(String code) {
        return store.findDictionary(code).orElseThrow(() -> new DictionaryNotFoundException(code));
    }

    private Mapping requireMapping(String code) {
        return store.findMapping(code).orElseThrow(() -> new MappingNotFoundException(code));
    }

    private long bump(CacheKey.Kind kind, String code, String tenant) {
        long revision = store.nextRevision();
        store.setRevision(kind, code, tenant, revision);
        return revision;
    }

    private void entriesChanged(String dictionary, String tenant, String code, String action, EntryValues values) {
        long revision = bump(CacheKey.Kind.DICTIONARY, dictionary, tenant);
        audit(tenant, "entry", dictionary + "/" + code, action, values == null ? Map.of() : detail(
                "label", values.label(), "parentCode", values.parentCode(), "active", values.active(),
                "validFrom", values.validFrom(), "validTo", values.validTo()));
        changed(Target.DICTIONARY, dictionary, tenant, revision, Change.ENTRIES_CHANGED);
    }

    private void mappingChanged(String mapping, String tenant, String source, String action, Map<String, Object> d) {
        long revision = bump(CacheKey.Kind.MAPPING, mapping, tenant);
        audit(tenant, "mapping_entry", mapping + "/" + source, action, d);
        changed(Target.MAPPING, mapping, tenant, revision, Change.ENTRIES_CHANGED);
    }

    private void changed(Target target, String code, String tenant, long revision, Change change) {
        CacheKey.Kind kind = target == Target.DICTIONARY ? CacheKey.Kind.DICTIONARY : CacheKey.Kind.MAPPING;
        tx.afterCommit(() -> {
            invalidator.afterWrite(kind, code, tenant, revision);
            events.accept(new DictionaryChangedEvent(target, code, tenant, revision, change));
        });
    }

    private void audit(String tenant, String kind, String code, String action, Map<String, Object> detail) {
        store.audit(new AuditRecord(now(), user(), tenant, kind, code, action, detail));
    }

    /** Map with the non-null values of the key/value pairs. */
    private static Map<String, Object> detail(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) {
                map.put((String) keyValues[i], keyValues[i + 1] instanceof java.time.LocalDate date
                        ? date.toString() : keyValues[i + 1]);
            }
        }
        return map;
    }

    private Instant now() {
        return clock.instant();
    }

    private String user() {
        return auditor.currentAuditor().orElse(null);
    }
}
