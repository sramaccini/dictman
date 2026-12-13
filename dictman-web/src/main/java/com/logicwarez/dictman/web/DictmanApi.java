package com.logicwarez.dictman.web;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.EntryValues;
import com.logicwarez.dictman.NewEntry;

/** Request and response bodies of the REST API. */
public final class DictmanApi {

    private DictmanApi() {
    }

    public record DictionaryRequest(String code, String name, String description, String parentDictionary) {
    }

    /** Entry to add ({@code code} required) or to update ({@code code} ignored, taken from the path). */
    public record EntryRequest(String code, String label, Map<String, String> labels, String parentCode,
                               Map<String, Object> attributes, Integer sortOrder, Boolean active, LocalDate validFrom,
                               LocalDate validTo) {

        public EntryValues values() {
            return new EntryValues(label, labels, parentCode, attributes, sortOrder == null ? 0 : sortOrder,
                    active == null || active, validFrom, validTo);
        }

        public NewEntry toNewEntry() {
            return new NewEntry(code, values());
        }
    }

    public record EntryView(String code, String tenant, String label, Map<String, String> labels, String parentCode,
                            Map<String, Object> attributes, int sortOrder, boolean active, LocalDate validFrom,
                            LocalDate validTo, long version) {

        public static EntryView of(Entry e) {
            return new EntryView(e.code(), e.tenant(), e.label(), e.labels(), e.parentCode(), e.attributes(),
                    e.sortOrder(), e.active(), e.validFrom(), e.validTo(), e.version());
        }

        public static List<EntryView> of(List<Entry> entries) {
            return entries.stream().map(EntryView::of).toList();
        }
    }

    public record Decoded(String code, String label) {
    }

    public record Encoded(String label, String code) {
    }

    public record MappingRequest(String code, String source, String target, String description) {
    }

    public record MappingTarget(String target) {
    }

    public record Translated(String source, String target) {
    }

    public record Reversed(String target, List<String> sources) {
    }
}
