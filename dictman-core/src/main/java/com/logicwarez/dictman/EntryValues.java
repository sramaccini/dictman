package com.logicwarez.dictman;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writable values of an entry (everything except its code), used to add and update entries.
 * See {@link Entry} for the meaning of each field.
 */
public record EntryValues(String label, Map<String, String> labels, String parentCode, Map<String, Object> attributes,
                          int sortOrder, boolean active, LocalDate validFrom, LocalDate validTo) {

    public EntryValues {
        labels = labels == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(labels));
        attributes = attributes == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    /** Active entry with only a default label. */
    public static EntryValues of(String label) {
        return new EntryValues(label, Map.of(), null, Map.of(), 0, true, null, null);
    }

    public EntryValues withLabel(String label) {
        return new EntryValues(label, labels, parentCode, attributes, sortOrder, active, validFrom, validTo);
    }

    /** Adds or replaces the description for a BCP 47 language tag. */
    public EntryValues withLabel(String languageTag, String text) {
        Map<String, String> copy = new LinkedHashMap<>(labels);
        copy.put(languageTag, text);
        return new EntryValues(label, copy, parentCode, attributes, sortOrder, active, validFrom, validTo);
    }

    public EntryValues withParent(String parentCode) {
        return new EntryValues(label, labels, parentCode, attributes, sortOrder, active, validFrom, validTo);
    }

    public EntryValues withAttribute(String name, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(attributes);
        copy.put(name, value);
        return new EntryValues(label, labels, parentCode, copy, sortOrder, active, validFrom, validTo);
    }

    public EntryValues withSortOrder(int sortOrder) {
        return new EntryValues(label, labels, parentCode, attributes, sortOrder, active, validFrom, validTo);
    }

    public EntryValues withActive(boolean active) {
        return new EntryValues(label, labels, parentCode, attributes, sortOrder, active, validFrom, validTo);
    }

    /** Validity {@code [validFrom, validTo)}; either bound may be {@code null}. */
    public EntryValues withValidity(LocalDate validFrom, LocalDate validTo) {
        return new EntryValues(label, labels, parentCode, attributes, sortOrder, active, validFrom, validTo);
    }
}
