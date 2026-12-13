package com.logicwarez.dictman;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Write side of dictman. Each call is one transaction; the cache of every node is invalidated after the commit.
 * Without {@link #forTenant(String)} the tenant comes from the {@code TenantResolver}: a tenant writes only its own
 * overrides, never global entries or definitions.
 */
public interface DictionaryAdmin {

    // --- Definitions (global only) ---

    List<Dictionary> dictionaries();

    Optional<Dictionary> dictionary(String code);

    Dictionary create(NewDictionary dictionary);

    Dictionary update(String dictionary, DictionaryUpdate update, long expectedVersion);

    /**
     * Deletes the dictionary with its entries and overrides.
     *
     * @throws EntryInUseException when it is the source or target of a mapping or the parent of another dictionary
     */
    void delete(String dictionary);

    List<Mapping> mappings();

    Optional<Mapping> mapping(String code);

    Mapping createMapping(NewMapping mapping);

    /** Deletes the mapping with all its pairs and overrides. */
    void deleteMapping(String mapping);

    // --- Entries (global, or overrides of the current tenant) ---

    /**
     * Rows of exactly the current tenant: global entries without tenant, only the tenant's overrides with a tenant.
     * Use {@link Dictionaries} for the merged view.
     */
    List<Entry> ownEntries(String dictionary);

    /** Adds an entry; for a tenant, a code that exists globally becomes an override. */
    Entry addEntry(String dictionary, NewEntry entry);

    Entry updateEntry(String dictionary, String code, EntryValues values, long expectedVersion);

    /**
     * Deletes the row; deleting a tenant's override brings back the global entry.
     *
     * @throws EntryInUseException when the code would disappear while child entries or mappings still use it
     */
    void deleteEntry(String dictionary, String code);

    ImportResult importEntries(String dictionary, List<NewEntry> entries, ImportMode mode);

    /** Pairs of exactly the current tenant (see {@link #ownEntries(String)}). */
    Map<String, String> ownMappingEntries(String mapping);

    /** Adds or replaces the target of a source code; both codes must exist in their dictionaries. */
    void putMappingEntry(String mapping, String sourceCode, String targetCode);

    /** @return false if the pair did not exist */
    boolean removeMappingEntry(String mapping, String sourceCode);

    ImportResult importMappingEntries(String mapping, Map<String, String> pairs, ImportMode mode);

    /** Writes on the given tenant's overrides; {@code null}: global rows. */
    DictionaryAdmin forTenant(String tenant);
}
