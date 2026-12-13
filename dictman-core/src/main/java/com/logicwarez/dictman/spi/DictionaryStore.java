package com.logicwarez.dictman.spi;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.logicwarez.dictman.Dictionary;
import com.logicwarez.dictman.DictionaryUpdate;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.EntryValues;
import com.logicwarez.dictman.Mapping;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.NewMapping;

/**
 * Persistence primitives used by the dictman services, which own the integrity rules (parents, cycles, references).
 * Not a public extension point in 0.x: the only production implementation is the PostgreSQL one of dictman-jdbc.
 *
 * <p>A {@code tenant} argument selects rows of exactly that tenant; {@code null} selects the global rows. Writes run
 * inside the caller's transaction. Unique violations surface as
 * {@link com.logicwarez.dictman.DuplicateCodeException}, version mismatches as
 * {@link com.logicwarez.dictman.VersionConflictException}, missing rows on update as the not-found exceptions.
 */
public interface DictionaryStore {

    /** New value of the shared revision sequence: greater than every value returned before. */
    long nextRevision();

    // --- Dictionaries ---

    Optional<Dictionary> findDictionary(String code);

    List<Dictionary> findDictionaries();

    Dictionary insertDictionary(NewDictionary dictionary, long revision, Instant now, String user);

    Dictionary updateDictionary(String code, DictionaryUpdate update, long expectedVersion, Instant now, String user);

    /** Deletes the dictionary, its entries of every tenant and its tenant revisions. */
    void deleteDictionary(String code);

    /** Some entry of the dictionary, of any tenant, has a parent code. */
    boolean anyEntryWithParent(String dictionary);

    /** Some other dictionary has this one as parent dictionary. */
    boolean hasChildDictionaries(String dictionary);

    /** The dictionary is the source or the target of a mapping. */
    boolean usedByMappings(String dictionary);

    // --- Entries ---

    List<Entry> findEntries(String dictionary, String tenant);

    Optional<Entry> findEntry(String dictionary, String tenant, String code);

    Entry insertEntry(String dictionary, String tenant, NewEntry entry, Instant now, String user);

    Entry updateEntry(String dictionary, String tenant, String code, EntryValues values, long expectedVersion,
                      Instant now, String user);

    boolean deleteEntry(String dictionary, String tenant, String code);

    /**
     * Some entry of any tenant has this code as parent: in the same dictionary when it has no parent dictionary, or
     * in a dictionary whose parent dictionary is this one.
     */
    boolean hasChildren(String dictionary, String code);

    /** Some pair of any tenant uses the code, as source of a mapping from the dictionary or target of one to it. */
    boolean isMapped(String dictionary, String code);

    // --- Mappings ---

    Optional<Mapping> findMapping(String code);

    List<Mapping> findMappings();

    Mapping insertMapping(NewMapping mapping, long revision, Instant now, String user);

    /** Deletes the mapping, its pairs of every tenant and its tenant revisions. */
    void deleteMapping(String code);

    /** Pairs source → target of exactly the tenant. */
    Map<String, String> findMappingEntries(String mapping, String tenant);

    void putMappingEntry(String mapping, String tenant, String sourceCode, String targetCode);

    boolean removeMappingEntry(String mapping, String tenant, String sourceCode);

    // --- Revisions and audit ---

    /** Revision of a tenant's overrides; 0 when the tenant never wrote. */
    long tenantRevision(CacheKey.Kind kind, String code, String tenant);

    /** Stores a new revision: on the definition with {@code tenant == null}, on the tenant's row otherwise. */
    void setRevision(CacheKey.Kind kind, String code, String tenant, long revision);

    void audit(AuditRecord record);

    /**
     * Current effective revision of each key ({@code max(global, tenant)}), or -1 when the dictionary or mapping
     * no longer exists. Used by the periodic revision check; stores may answer in one query.
     */
    default Map<CacheKey, Long> revisions(Collection<CacheKey> keys) {
        Map<CacheKey, Long> result = new LinkedHashMap<>();
        for (CacheKey key : keys) {
            Optional<Long> global = key.kind() == CacheKey.Kind.DICTIONARY
                    ? findDictionary(key.code()).map(Dictionary::revision)
                    : findMapping(key.code()).map(Mapping::revision);
            long tenant = key.tenant() == null ? 0 : tenantRevision(key.kind(), key.code(), key.tenant());
            result.put(key, global.map(g -> Math.max(g, tenant)).orElse(-1L));
        }
        return result;
    }
}
