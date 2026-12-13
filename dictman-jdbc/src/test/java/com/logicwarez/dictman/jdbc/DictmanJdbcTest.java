package com.logicwarez.dictman.jdbc;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Schema qualification of the queries; no database needed. */
class DictmanJdbcTest {

    private final DictmanJdbc jdbc = new DictmanJdbc(JdbcClient.create(new DriverManagerDataSource()), "dm");

    @Test
    void qualifiesTablesAndSequence() {
        assertThat(jdbc.qualify("SELECT nextval('dictman_revision_seq')"))
                .isEqualTo("SELECT nextval('dm.dictman_revision_seq')");
        assertThat(jdbc.qualify("""
                DELETE FROM dictionary_entry e USING dictionary d WHERE d.id = e.dictionary_id"""))
                .isEqualTo("DELETE FROM dm.dictionary_entry e USING dm.dictionary d WHERE d.id = e.dictionary_id");
        assertThat(jdbc.qualify("SELECT 1 FROM mapping m JOIN dictionary s ON s.id = m.source_dictionary_id"
                + " JOIN mapping_tenant_revision r ON true"))
                .isEqualTo("SELECT 1 FROM dm.mapping m JOIN dm.dictionary s ON s.id = m.source_dictionary_id"
                        + " JOIN dm.mapping_tenant_revision r ON true");
        assertThat(jdbc.qualify("INSERT INTO dictman_audit (at) VALUES (now())"))
                .isEqualTo("INSERT INTO dm.dictman_audit (at) VALUES (now())");
        assertThat(jdbc.qualify("UPDATE dictionary SET revision = 1 WHERE code = 'dictionary'"))
                .as("column values are not touched")
                .isEqualTo("UPDATE dm.dictionary SET revision = 1 WHERE code = 'dictionary'");
    }

    @Test
    void rejectsUnsafeSchemaNames() {
        assertThatThrownBy(() -> new DictmanJdbc(JdbcClient.create(new DriverManagerDataSource()), "x; drop"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
