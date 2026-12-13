package com.logicwarez.dictman.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;

import com.logicwarez.dictman.Dictionary;
import com.logicwarez.dictman.DictionaryNotFoundException;
import com.logicwarez.dictman.DictionaryUpdate;
import com.logicwarez.dictman.DuplicateCodeException;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.EntryNotFoundException;
import com.logicwarez.dictman.EntryValues;
import com.logicwarez.dictman.Mapping;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.NewMapping;
import com.logicwarez.dictman.VersionConflictException;
import com.logicwarez.dictman.spi.AuditRecord;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryStore;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link DictionaryStore} on PostgreSQL with {@code JdbcClient}. A null tenant is passed to SQL as {@code ''} and
 * stored as NULL ({@code nullif}), so no query depends on the type inference of null parameters.
 */
public class JdbcDictionaryStore implements DictionaryStore {

    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };
    private static final TypeReference<Map<String, Object>> OBJECT_MAP = new TypeReference<>() { };

    private static final String DICTIONARY_COLUMNS = """
            d.code, d.name, d.description, p.code AS parent_code, d.revision, d.version, d.created_at, d.created_by,
            d.updated_at, d.updated_by""";
    private static final String DICTIONARY_FROM = """
            FROM dictionary d LEFT JOIN dictionary p ON p.id = d.parent_dictionary_id""";
    private static final String ENTRY_COLUMNS = """
            e.code, e.tenant, e.label, e.labels::text AS labels, e.parent_code, e.attributes::text AS attributes,
            e.sort_order, e.active, e.valid_from, e.valid_to, e.version""";
    private static final String MAPPING_COLUMNS = """
            m.code, s.code AS source_code, t.code AS target_code, m.description, m.revision, m.version, m.created_at,
            m.created_by, m.updated_at, m.updated_by""";
    private static final String MAPPING_FROM = """
            FROM mapping m JOIN dictionary s ON s.id = m.source_dictionary_id
            JOIN dictionary t ON t.id = m.target_dictionary_id""";

    private final DictmanJdbc jdbc;
    private final JsonMapper json;

    public JdbcDictionaryStore(DictmanJdbc jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private static String t(String tenant) {
        return tenant == null ? "" : tenant;
    }

    private static OffsetDateTime ts(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    @Override
    public long nextRevision() {
        return jdbc.sql("SELECT nextval('dictman_revision_seq')").query(Long.class).single();
    }

    // --- Dictionaries ---

    private static Dictionary dictionary(ResultSet rs, int row) throws SQLException {
        return new Dictionary(rs.getString("code"), rs.getString("name"), rs.getString("description"),
                rs.getString("parent_code"), rs.getLong("revision"), rs.getLong("version"),
                instant(rs, "created_at"), rs.getString("created_by"), instant(rs, "updated_at"),
                rs.getString("updated_by"));
    }

    @Override
    public Optional<Dictionary> findDictionary(String code) {
        return jdbc.sql("SELECT " + DICTIONARY_COLUMNS + " " + DICTIONARY_FROM + " WHERE d.code = :code")
                .param("code", code).query(JdbcDictionaryStore::dictionary).optional();
    }

    @Override
    public List<Dictionary> findDictionaries() {
        return jdbc.sql("SELECT " + DICTIONARY_COLUMNS + " " + DICTIONARY_FROM + " ORDER BY d.code")
                .query(JdbcDictionaryStore::dictionary).list();
    }

    @Override
    public Dictionary insertDictionary(NewDictionary d, long revision, Instant now, String user) {
        try {
            jdbc.sql("""
                            INSERT INTO dictionary (code, name, description, parent_dictionary_id, revision, created_at,
                                                    created_by, updated_at, updated_by)
                            VALUES (:code, :name, :description,
                                    (SELECT id FROM dictionary WHERE code = :parent), :revision, :now, :user, :now, :user)""")
                    .param("code", d.code()).param("name", d.name()).param("description", d.description())
                    .param("parent", d.parentDictionary()).param("revision", revision).param("now", ts(now))
                    .param("user", user).update();
        } catch (DuplicateKeyException e) {
            throw new DuplicateCodeException("dictionary " + d.code());
        }
        return findDictionary(d.code()).orElseThrow();
    }

    @Override
    public Dictionary updateDictionary(String code, DictionaryUpdate u, long expectedVersion, Instant now,
                                       String user) {
        int updated = jdbc.sql("""
                        UPDATE dictionary SET name = :name, description = :description,
                               parent_dictionary_id = (SELECT id FROM dictionary WHERE code = :parent),
                               version = version + 1, updated_at = :now, updated_by = :user
                        WHERE code = :code AND version = :version""")
                .param("name", u.name()).param("description", u.description()).param("parent", u.parentDictionary())
                .param("now", ts(now)).param("user", user).param("code", code).param("version", expectedVersion)
                .update();
        if (updated == 0) {
            Dictionary current = findDictionary(code).orElseThrow(() -> new DictionaryNotFoundException(code));
            throw new VersionConflictException("dictionary " + code, expectedVersion, current.version());
        }
        return findDictionary(code).orElseThrow();
    }

    @Override
    public void deleteDictionary(String code) {
        jdbc.sql("DELETE FROM dictionary WHERE code = :code").param("code", code).update();
    }

    @Override
    public boolean anyEntryWithParent(String dictionary) {
        return exists("""
                SELECT EXISTS (SELECT 1 FROM dictionary_entry e JOIN dictionary d ON d.id = e.dictionary_id
                               WHERE d.code = :dictionary AND e.parent_code IS NOT NULL)""", Map.of("dictionary",
                dictionary));
    }

    @Override
    public boolean hasChildDictionaries(String dictionary) {
        return exists("""
                SELECT EXISTS (SELECT 1 FROM dictionary c JOIN dictionary p ON p.id = c.parent_dictionary_id
                               WHERE p.code = :dictionary)""", Map.of("dictionary", dictionary));
    }

    @Override
    public boolean usedByMappings(String dictionary) {
        return exists("SELECT EXISTS (SELECT 1 " + MAPPING_FROM + " WHERE s.code = :dictionary OR t.code = :dictionary)",
                Map.of("dictionary", dictionary));
    }

    private boolean exists(String sql, Map<String, ?> params) {
        return Boolean.TRUE.equals(jdbc.sql(sql).params(params).query(Boolean.class).single());
    }

    // --- Entries ---

    private Entry entry(ResultSet rs, int row) throws SQLException {
        return new Entry(rs.getString("code"), rs.getString("tenant"), rs.getString("label"),
                json.readValue(rs.getString("labels"), STRING_MAP), rs.getString("parent_code"),
                json.readValue(rs.getString("attributes"), OBJECT_MAP), rs.getInt("sort_order"),
                rs.getBoolean("active"), rs.getObject("valid_from", LocalDate.class),
                rs.getObject("valid_to", LocalDate.class), rs.getLong("version"));
    }

    @Override
    public List<Entry> findEntries(String dictionary, String tenant) {
        return jdbc.sql("SELECT " + ENTRY_COLUMNS + """
                         FROM dictionary_entry e JOIN dictionary d ON d.id = e.dictionary_id
                        WHERE d.code = :dictionary AND coalesce(e.tenant, '') = :tenant
                        ORDER BY e.sort_order, e.code""")
                .param("dictionary", dictionary).param("tenant", t(tenant)).query(this::entry).list();
    }

    @Override
    public Optional<Entry> findEntry(String dictionary, String tenant, String code) {
        return jdbc.sql("SELECT " + ENTRY_COLUMNS + """
                         FROM dictionary_entry e JOIN dictionary d ON d.id = e.dictionary_id
                        WHERE d.code = :dictionary AND coalesce(e.tenant, '') = :tenant AND e.code = :code""")
                .param("dictionary", dictionary).param("tenant", t(tenant)).param("code", code)
                .query(this::entry).optional();
    }

    @Override
    public Entry insertEntry(String dictionary, String tenant, NewEntry e, Instant now, String user) {
        EntryValues v = e.values();
        try {
            int inserted = jdbc.sql("""
                            INSERT INTO dictionary_entry (dictionary_id, tenant, code, label, labels, parent_code,
                                    attributes, sort_order, active, valid_from, valid_to, created_at, created_by,
                                    updated_at, updated_by)
                            SELECT d.id, nullif(:tenant, ''), :code, :label, CAST(:labels AS jsonb), :parent,
                                   CAST(:attributes AS jsonb), :sortOrder, :active, :validFrom, :validTo, :now, :user,
                                   :now, :user
                              FROM dictionary d WHERE d.code = :dictionary""")
                    .param("tenant", t(tenant)).param("code", e.code()).params(values(v))
                    .param("now", ts(now)).param("user", user).param("dictionary", dictionary).update();
            if (inserted == 0) {
                throw new DictionaryNotFoundException(dictionary);
            }
        } catch (DuplicateKeyException ex) {
            throw new DuplicateCodeException("entry " + dictionary + "/" + e.code());
        }
        return findEntry(dictionary, tenant, e.code()).orElseThrow();
    }

    private Map<String, Object> values(EntryValues v) {
        Map<String, Object> params = new HashMap<>();
        params.put("label", v.label());
        params.put("labels", json.writeValueAsString(v.labels()));
        params.put("parent", v.parentCode());
        params.put("attributes", json.writeValueAsString(v.attributes()));
        params.put("sortOrder", v.sortOrder());
        params.put("active", v.active());
        params.put("validFrom", v.validFrom());
        params.put("validTo", v.validTo());
        return params;
    }

    @Override
    public Entry updateEntry(String dictionary, String tenant, String code, EntryValues v, long expectedVersion,
                             Instant now, String user) {
        int updated = jdbc.sql("""
                        UPDATE dictionary_entry e
                           SET label = :label, labels = CAST(:labels AS jsonb), parent_code = :parent,
                               attributes = CAST(:attributes AS jsonb), sort_order = :sortOrder, active = :active,
                               valid_from = :validFrom, valid_to = :validTo, version = e.version + 1,
                               updated_at = :now, updated_by = :user
                          FROM dictionary d
                         WHERE d.id = e.dictionary_id AND d.code = :dictionary AND coalesce(e.tenant, '') = :tenant
                           AND e.code = :code AND e.version = :version""")
                .params(values(v)).param("now", ts(now)).param("user", user).param("dictionary", dictionary)
                .param("tenant", t(tenant)).param("code", code).param("version", expectedVersion).update();
        if (updated == 0) {
            Entry current = findEntry(dictionary, tenant, code)
                    .orElseThrow(() -> new EntryNotFoundException(dictionary, code));
            throw new VersionConflictException("entry " + dictionary + "/" + code, expectedVersion,
                    current.version());
        }
        return findEntry(dictionary, tenant, code).orElseThrow();
    }

    @Override
    public boolean deleteEntry(String dictionary, String tenant, String code) {
        return jdbc.sql("""
                        DELETE FROM dictionary_entry e USING dictionary d
                         WHERE d.id = e.dictionary_id AND d.code = :dictionary AND coalesce(e.tenant, '') = :tenant
                           AND e.code = :code""")
                .param("dictionary", dictionary).param("tenant", t(tenant)).param("code", code).update() > 0;
    }

    @Override
    public boolean hasChildren(String dictionary, String code) {
        return exists("""
                SELECT EXISTS (SELECT 1 FROM dictionary_entry e JOIN dictionary d ON d.id = e.dictionary_id
                                 LEFT JOIN dictionary p ON p.id = d.parent_dictionary_id
                                WHERE e.parent_code = :code
                                  AND ((p.id IS NULL AND d.code = :dictionary) OR p.code = :dictionary))""",
                Map.of("dictionary", dictionary, "code", code));
    }

    @Override
    public boolean isMapped(String dictionary, String code) {
        return exists("""
                SELECT EXISTS (SELECT 1 FROM mapping_entry me JOIN mapping m ON m.id = me.mapping_id
                                 JOIN dictionary s ON s.id = m.source_dictionary_id
                                 JOIN dictionary t ON t.id = m.target_dictionary_id
                                WHERE (s.code = :dictionary AND me.source_code = :code)
                                   OR (t.code = :dictionary AND me.target_code = :code))""",
                Map.of("dictionary", dictionary, "code", code));
    }

    // --- Mappings ---

    private static Mapping mapping(ResultSet rs, int row) throws SQLException {
        return new Mapping(rs.getString("code"), rs.getString("source_code"), rs.getString("target_code"),
                rs.getString("description"), rs.getLong("revision"), rs.getLong("version"),
                instant(rs, "created_at"), rs.getString("created_by"), instant(rs, "updated_at"),
                rs.getString("updated_by"));
    }

    @Override
    public Optional<Mapping> findMapping(String code) {
        return jdbc.sql("SELECT " + MAPPING_COLUMNS + " " + MAPPING_FROM + " WHERE m.code = :code")
                .param("code", code).query(JdbcDictionaryStore::mapping).optional();
    }

    @Override
    public List<Mapping> findMappings() {
        return jdbc.sql("SELECT " + MAPPING_COLUMNS + " " + MAPPING_FROM + " ORDER BY m.code")
                .query(JdbcDictionaryStore::mapping).list();
    }

    @Override
    public Mapping insertMapping(NewMapping m, long revision, Instant now, String user) {
        try {
            jdbc.sql("""
                            INSERT INTO mapping (code, source_dictionary_id, target_dictionary_id, description, revision,
                                                 created_at, created_by, updated_at, updated_by)
                            SELECT :code, s.id, t.id, :description, :revision, :now, :user, :now, :user
                              FROM dictionary s JOIN dictionary t ON t.code = :target WHERE s.code = :source""")
                    .param("code", m.code()).param("description", m.description()).param("revision", revision)
                    .param("now", ts(now)).param("user", user).param("source", m.source())
                    .param("target", m.target()).update();
        } catch (DuplicateKeyException e) {
            throw new DuplicateCodeException("mapping " + m.code());
        }
        return findMapping(m.code()).orElseThrow();
    }

    @Override
    public void deleteMapping(String code) {
        jdbc.sql("DELETE FROM mapping WHERE code = :code").param("code", code).update();
    }

    @Override
    public Map<String, String> findMappingEntries(String mapping, String tenant) {
        Map<String, String> pairs = new TreeMap<>();
        jdbc.sql("""
                        SELECT me.source_code, me.target_code FROM mapping_entry me JOIN mapping m ON m.id = me.mapping_id
                         WHERE m.code = :mapping AND coalesce(me.tenant, '') = :tenant""")
                .param("mapping", mapping).param("tenant", t(tenant))
                .query(rs -> {
                    pairs.put(rs.getString("source_code"), rs.getString("target_code"));
                });
        return pairs;
    }

    @Override
    public void putMappingEntry(String mapping, String tenant, String sourceCode, String targetCode) {
        jdbc.sql("""
                        INSERT INTO mapping_entry (mapping_id, tenant, source_code, target_code)
                        SELECT m.id, nullif(:tenant, ''), :source, :target FROM mapping m WHERE m.code = :mapping
                        ON CONFLICT (mapping_id, (coalesce(tenant, '')), source_code)
                        DO UPDATE SET target_code = EXCLUDED.target_code""")
                .param("tenant", t(tenant)).param("source", sourceCode).param("target", targetCode)
                .param("mapping", mapping).update();
    }

    @Override
    public boolean removeMappingEntry(String mapping, String tenant, String sourceCode) {
        return jdbc.sql("""
                        DELETE FROM mapping_entry me USING mapping m
                         WHERE m.id = me.mapping_id AND m.code = :mapping AND coalesce(me.tenant, '') = :tenant
                           AND me.source_code = :source""")
                .param("mapping", mapping).param("tenant", t(tenant)).param("source", sourceCode).update() > 0;
    }

    // --- Revisions and audit ---

    @Override
    public long tenantRevision(CacheKey.Kind kind, String code, String tenant) {
        String sql = kind == CacheKey.Kind.DICTIONARY
                ? """
                SELECT r.revision FROM dictionary_tenant_revision r JOIN dictionary d ON d.id = r.dictionary_id
                 WHERE d.code = :code AND r.tenant = :tenant"""
                : """
                SELECT r.revision FROM mapping_tenant_revision r JOIN mapping m ON m.id = r.mapping_id
                 WHERE m.code = :code AND r.tenant = :tenant""";
        return jdbc.sql(sql).param("code", code).param("tenant", tenant).query(Long.class).optional().orElse(0L);
    }

    @Override
    public void setRevision(CacheKey.Kind kind, String code, String tenant, long revision) {
        boolean dictionary = kind == CacheKey.Kind.DICTIONARY;
        if (tenant == null) {
            jdbc.sql(dictionary ? "UPDATE dictionary SET revision = :revision WHERE code = :code"
                            : "UPDATE mapping SET revision = :revision WHERE code = :code")
                    .param("revision", revision).param("code", code).update();
            return;
        }
        jdbc.sql(dictionary
                        ? """
                        INSERT INTO dictionary_tenant_revision (dictionary_id, tenant, revision)
                        SELECT id, :tenant, :revision FROM dictionary WHERE code = :code
                        ON CONFLICT (dictionary_id, tenant) DO UPDATE SET revision = EXCLUDED.revision"""
                        : """
                        INSERT INTO mapping_tenant_revision (mapping_id, tenant, revision)
                        SELECT id, :tenant, :revision FROM mapping WHERE code = :code
                        ON CONFLICT (mapping_id, tenant) DO UPDATE SET revision = EXCLUDED.revision""")
                .param("tenant", tenant).param("revision", revision).param("code", code).update();
    }

    @Override
    public void audit(AuditRecord r) {
        jdbc.sql("""
                        INSERT INTO dictman_audit (at, actor, tenant, object_kind, object_code, action, detail)
                        VALUES (:at, :actor, nullif(:tenant, ''), :kind, :code, :action, CAST(:detail AS jsonb))""")
                .param("at", ts(r.at())).param("actor", r.actor()).param("tenant", t(r.tenant()))
                .param("kind", r.objectKind()).param("code", r.objectCode()).param("action", r.action())
                .param("detail", json.writeValueAsString(r.detail())).update();
    }

    /** Two queries per kind instead of two per key: the revision check runs every minute on every cached key. */
    @Override
    public Map<CacheKey, Long> revisions(Collection<CacheKey> keys) {
        Map<CacheKey, Long> result = new LinkedHashMap<>();
        for (CacheKey.Kind kind : CacheKey.Kind.values()) {
            Set<String> codes = keys.stream().filter(k -> k.kind() == kind).map(CacheKey::code)
                    .collect(Collectors.toSet());
            if (codes.isEmpty()) {
                continue;
            }
            boolean dictionary = kind == CacheKey.Kind.DICTIONARY;
            Map<String, Long> global = new HashMap<>();
            jdbc.sql(dictionary ? "SELECT code, revision FROM dictionary WHERE code IN (:codes)"
                            : "SELECT code, revision FROM mapping WHERE code IN (:codes)")
                    .param("codes", codes).query(rs -> {
                        global.put(rs.getString("code"), rs.getLong("revision"));
                    });
            Map<String, Long> tenants = new HashMap<>();
            jdbc.sql(dictionary
                            ? """
                            SELECT d.code, r.tenant, r.revision FROM dictionary_tenant_revision r
                              JOIN dictionary d ON d.id = r.dictionary_id WHERE d.code IN (:codes)"""
                            : """
                            SELECT m.code, r.tenant, r.revision FROM mapping_tenant_revision r
                              JOIN mapping m ON m.id = r.mapping_id WHERE m.code IN (:codes)""")
                    .param("codes", codes).query(rs -> {
                        tenants.put(rs.getString("code") + "\u0000" + rs.getString("tenant"), rs.getLong("revision"));
                    });
            for (CacheKey key : keys) {
                if (key.kind() != kind) {
                    continue;
                }
                Long g = global.get(key.code());
                long tenant = key.tenant() == null ? 0 : tenants.getOrDefault(key.code() + "\u0000" + key.tenant(), 0L);
                result.put(key, g == null ? -1L : Math.max(g, tenant));
            }
        }
        return result;
    }
}
