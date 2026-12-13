package com.logicwarez.dictman;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Read side of dictman, always served from the cache. Without {@link #forTenant(String)} the tenant comes from the
 * {@code TenantResolver}; an unknown dictionary or mapping is an error ({@link DictionaryNotFoundException},
 * {@link MappingNotFoundException}), an unknown code is an empty result.
 */
public interface Dictionaries {

    /** Entry by code, active or not, whatever its validity. */
    Optional<Entry> entry(String dictionary, String code);

    /** Code → default description; works for inactive and expired entries (historical data). */
    Optional<String> decode(String dictionary, String code);

    /** Code → description in the locale (exact tag, then language, then the default label). */
    Optional<String> decode(String dictionary, String code, Locale locale);

    /** Like {@link #decode(String, String)} but returns the code itself when it is unknown: handy in views. */
    default String decodeOrCode(String dictionary, String code) {
        return decode(dictionary, code).orElse(code);
    }

    /**
     * Description → code, trimmed and case-insensitive. Active entries valid today are searched first, then all
     * the others.
     *
     * @throws AmbiguousLabelException when more entries of the chosen group have that description
     */
    Optional<String> encode(String dictionary, String label);

    /** Like {@link #encode(String, String)}, searching the localized descriptions first. */
    Optional<String> encode(String dictionary, String label, Locale locale);

    /** Active entries valid today, in display order. */
    List<Entry> entries(String dictionary);

    List<Entry> entries(String dictionary, EntryFilter filter);

    /** The code exists, is active and valid today: what a form should accept. */
    boolean isValid(String dictionary, String code);

    /** Immutable view of the whole dictionary, for bulk reads. */
    DictionarySnapshot snapshot(String dictionary);

    // --- Hierarchies ---

    /** Parent entry: in the dictionary's parent dictionary when it has one, otherwise in the same dictionary. */
    Optional<Entry> parent(String dictionary, String code);

    /** Children in the same dictionary, active or not. */
    List<Entry> children(String dictionary, String code);

    /** Entries of {@code childDictionary} whose parent is {@code code} (e.g. the provinces of a region). */
    List<Entry> children(String dictionary, String code, String childDictionary);

    /** From the parent up to the root; empty for a root or an unknown code. */
    List<Entry> ancestors(String dictionary, String code);

    // --- Code translation ---

    /** Source code → target code. */
    Optional<String> translate(String mapping, String sourceCode);

    /**
     * Target code → source code.
     *
     * @throws AmbiguousMappingException when more sources map to the target
     */
    Optional<String> reverse(String mapping, String targetCode);

    /** Every source code mapped to the target code, sorted. */
    List<String> reverseAll(String mapping, String targetCode);

    MappingSnapshot mappingSnapshot(String mapping);

    /** Explicit view of a tenant; {@code null}: global view. Ignored when tenants are disabled. */
    Dictionaries forTenant(String tenant);
}
