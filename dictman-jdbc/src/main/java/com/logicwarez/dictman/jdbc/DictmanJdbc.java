package com.logicwarez.dictman.jdbc;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * JdbcClient for the dictman tables: with {@code dictman.schema} set it qualifies the tables (after FROM, JOIN, INTO,
 * UPDATE, USING) and the revision sequence with the schema, so the queries do not depend on the application's
 * search_path.
 */
public class DictmanJdbc {

    private static final Pattern TABLE = Pattern.compile(
            "(?i)\\b(FROM|JOIN|INTO|UPDATE|USING)(\\s+)(dictionary_entry|dictionary_tenant_revision|dictionary"
                    + "|mapping_entry|mapping_tenant_revision|mapping|dictman_audit)\\b");
    private static final Pattern SEQUENCE = Pattern.compile("nextval\\('dictman_revision_seq'\\)");
    private static final Pattern SCHEMA = Pattern.compile("^[a-z_][a-z0-9_]{0,62}$");

    private final JdbcClient jdbc;
    private final String schema;
    private final Map<String, String> qualified = new ConcurrentHashMap<>();

    public DictmanJdbc(JdbcClient jdbc, String schema) {
        if (schema != null && !schema.isBlank() && !SCHEMA.matcher(schema).matches()) {
            throw new IllegalArgumentException("Invalid dictman.schema: " + schema);
        }
        this.jdbc = jdbc;
        this.schema = schema == null || schema.isBlank() ? null : schema;
    }

    public JdbcClient.StatementSpec sql(String sql) {
        return jdbc.sql(schema == null ? sql : qualified.computeIfAbsent(sql, this::qualify));
    }

    String qualify(String sql) {
        String tables = TABLE.matcher(sql).replaceAll(m -> Matcher.quoteReplacement(
                m.group(1) + m.group(2) + schema + "." + m.group(3)));
        return SEQUENCE.matcher(tables).replaceAll(Matcher.quoteReplacement(
                "nextval('" + schema + ".dictman_revision_seq')"));
    }
}
