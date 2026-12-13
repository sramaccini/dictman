package com.logicwarez.dictman.redis;

import java.util.List;
import java.util.Map;

import com.logicwarez.dictman.DictionarySnapshot;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.MappingSnapshot;
import com.logicwarez.dictman.Snapshot;

import tools.jackson.databind.json.JsonMapper;

/** JSON form of the snapshots stored in Redis; the indexes are rebuilt on read. */
final class SnapshotCodec {

    /** Serialized form: {@code entries} for dictionaries, {@code pairs} and source/target for mappings. */
    record Stored(String type, String code, String tenant, long globalRevision, long tenantRevision,
                  String parentDictionary, List<Entry> entries, String source, String target,
                  Map<String, String> pairs) {
    }

    private final JsonMapper json;

    SnapshotCodec(JsonMapper json) {
        this.json = json;
    }

    String write(Snapshot snapshot) {
        Stored stored = switch (snapshot) {
            case DictionarySnapshot d -> new Stored("dictionary", d.code(), d.tenant(), d.globalRevision(),
                    d.tenantRevision(), d.parentDictionary(), d.entries(), null, null, null);
            case MappingSnapshot m -> new Stored("mapping", m.code(), m.tenant(), m.globalRevision(),
                    m.tenantRevision(), null, null, m.source(), m.target(), m.pairs());
        };
        return json.writeValueAsString(stored);
    }

    Snapshot read(String value) {
        Stored s = json.readValue(value, Stored.class);
        return "mapping".equals(s.type())
                ? new MappingSnapshot(s.code(), s.source(), s.target(), s.tenant(), s.globalRevision(),
                s.tenantRevision(), s.pairs() == null ? Map.of() : s.pairs())
                : new DictionarySnapshot(s.code(), s.parentDictionary(), s.tenant(), s.globalRevision(),
                s.tenantRevision(), s.entries() == null ? List.of() : s.entries());
    }
}
