package com.logicwarez.dictman;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Entry of a dictionary as seen by a reader: for a tenant, the tenant's override when there is one, otherwise the
 * global entry.
 *
 * @param code       code of the entry, unique in the dictionary (case-sensitive)
 * @param tenant     tenant that owns this row; {@code null}: global entry
 * @param label      default description
 * @param labels     localized descriptions by BCP 47 language tag ({@code it}, {@code en}, {@code pt-BR})
 * @param parentCode optional code of the parent entry, in the dictionary's {@code parentDictionary} when set,
 *                   otherwise in the same dictionary
 * @param attributes free additional data (stored as JSON)
 * @param sortOrder  order in lists, then by code
 * @param active     false: no longer selectable but still decoded (historical data)
 * @param validFrom  first day of validity, inclusive; {@code null}: no lower bound
 * @param validTo    end of validity, exclusive; {@code null}: no upper bound
 * @param version    optimistic locking of the row
 */
public record Entry(String code, String tenant, String label, Map<String, String> labels, String parentCode,
                    Map<String, Object> attributes, int sortOrder, boolean active, LocalDate validFrom,
                    LocalDate validTo, long version) {

    public Entry {
        labels = labels == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(labels));
        attributes = attributes == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    /** Whether the entry is valid on the given day (ignores {@link #active()}). */
    public boolean validAt(LocalDate day) {
        return (validFrom == null || !day.isBefore(validFrom)) && (validTo == null || day.isBefore(validTo));
    }

    /** Description in the given locale: exact tag, then language only, then the default label. */
    public String label(Locale locale) {
        if (locale == null || labels.isEmpty()) {
            return label;
        }
        String exact = labels.get(locale.toLanguageTag());
        if (exact != null) {
            return exact;
        }
        String language = labels.get(locale.getLanguage());
        return language != null ? language : label;
    }

    /** The values of this entry, to build an update. */
    public EntryValues values() {
        return new EntryValues(label, labels, parentCode, attributes, sortOrder, active, validFrom, validTo);
    }
}
