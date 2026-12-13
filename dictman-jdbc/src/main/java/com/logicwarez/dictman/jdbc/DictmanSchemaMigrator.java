package com.logicwarez.dictman.jdbc;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.beans.factory.InitializingBean;

import com.logicwarez.dictman.autoconfigure.DictmanProperties;

/**
 * Applies the dictman migrations at startup with a private Flyway instance and its own history table. It is not a
 * bean of type Flyway: otherwise Spring Boot's auto-configuration would turn off the application's Flyway.
 */
public class DictmanSchemaMigrator implements InitializingBean {

    private final DataSource dataSource;
    private final DictmanProperties.Flyway properties;
    private final String schema;

    public DictmanSchemaMigrator(DataSource dataSource, DictmanProperties.Flyway properties, String schema) {
        this.dataSource = dataSource;
        this.properties = properties;
        this.schema = schema == null || schema.isBlank() ? null : schema;
    }

    @Override
    public void afterPropertiesSet() {
        if (!properties.enabled()) {
            return;
        }
        FluentConfiguration flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations(properties.locations().toArray(String[]::new))
                .table(properties.table())
                // Schema already used by the application: start without rejecting a non-empty schema
                .baselineOnMigrate(true)
                .baselineVersion("0");
        if (schema != null) {
            // Schema created if missing; history and tables in that schema (search_path of the migrations)
            flyway.schemas(schema).defaultSchema(schema);
        }
        flyway.load().migrate();
    }
}
