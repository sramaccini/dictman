package com.logicwarez.dictman;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Immutable view of a whole dictionary for one tenant (global entries merged with the tenant's overrides), with the
 * indexes used to decode and encode. Built once per load and shared by all readers.
 */
public final class DictionarySnapshot implements Snapshot {

    private static final Comparator<Entry> ORDER = Comparator.comparingInt(Entry::sortOrder).thenComparing(Entry::code);

    private final String code;
    private final String parentDictionary;
    private final String tenant;
    private final long globalRevision;
    private final long tenantRevision;
    private final List<Entry> entries;
    private final Map<String, Entry> byCode;
    private final Map<String, List<Entry>> byParent;
    /** Normalized label → entries, for the default label ("") and for each language tag. */
    private final Map<String, Map<String, List<Entry>>> byLabel;

    public DictionarySnapshot(String code, String parentDictionary, String tenant, long globalRevision,
                              long tenantRevision, Collection<Entry> mergedEntries) {
        this.code = code;
        this.parentDictionary = parentDictionary;
        this.tenant = tenant;
        this.globalRevision = globalRevision;
        this.tenantRevision = tenantRevision;
        List<Entry> sorted = new ArrayList<>(mergedEntries);
        sorted.sort(ORDER);
        this.entries = List.copyOf(sorted);
        Map<String, Entry> codes = new LinkedHashMap<>();
        Map<String, List<Entry>> parents = new HashMap<>();
        Map<String, Map<String, List<Entry>>> labels = new HashMap<>();
        for (Entry e : entries) {
            codes.put(e.code(), e);
            if (e.parentCode() != null) {
                parents.computeIfAbsent(e.parentCode(), k -> new ArrayList<>()).add(e);
            }
            labels.computeIfAbsent("", k -> new HashMap<>())
                    .computeIfAbsent(normalize(e.label()), k -> new ArrayList<>()).add(e);
            e.labels().forEach((tag, text) -> labels.computeIfAbsent(tag, k -> new HashMap<>())
                    .computeIfAbsent(normalize(text), k -> new ArrayList<>()).add(e));
        }
        this.byCode = Collections.unmodifiableMap(codes);
        parents.replaceAll((k, v) -> List.copyOf(v));
        this.byParent = Map.copyOf(parents);
        labels.values().forEach(m -> m.replaceAll((k, v) -> List.copyOf(v)));
        this.byLabel = labels;
    }

    /** Trimmed and lower-cased, as compared by {@link Dictionaries#encode}. */
    public static String normalize(String label) {
        return label == null ? "" : label.strip().toLowerCase(Locale.ROOT);
    }

    @Override
    public String code() {
        return code;
    }

    /** Dictionary of the parent entries; {@code null}: the same dictionary. */
    public String parentDictionary() {
        return parentDictionary;
    }

    @Override
    public String tenant() {
        return tenant;
    }

    @Override
    public long globalRevision() {
        return globalRevision;
    }

    @Override
    public long tenantRevision() {
        return tenantRevision;
    }

    /** Every entry, active or not, in display order (sort order, then code). */
    public List<Entry> entries() {
        return entries;
    }

    public Optional<Entry> entry(String entryCode) {
        return Optional.ofNullable(byCode.get(entryCode));
    }

    /** Entries whose parent code is the given one, in display order. */
    public List<Entry> childrenOf(String parentCode) {
        return byParent.getOrDefault(parentCode, List.of());
    }

    /**
     * Entries whose description matches (trimmed, case-insensitive). With a locale, the localized descriptions of the
     * exact tag are searched first, then those of the language, then the default labels.
     */
    public List<Entry> byLabel(String label, Locale locale) {
        String key = normalize(label);
        if (locale != null) {
            List<Entry> exact = lookup(locale.toLanguageTag(), key);
            if (!exact.isEmpty()) {
                return exact;
            }
            List<Entry> language = lookup(locale.getLanguage(), key);
            if (!language.isEmpty()) {
                return language;
            }
        }
        return lookup("", key);
    }

    private List<Entry> lookup(String tag, String key) {
        Map<String, List<Entry>> index = byLabel.get(tag);
        return index == null ? List.of() : index.getOrDefault(key, List.of());
    }

    @Override
    public String toString() {
        return "DictionarySnapshot[" + code + ", tenant=" + tenant + ", revision=" + revision() + ", entries="
                + entries.size() + "]";
    }
}
