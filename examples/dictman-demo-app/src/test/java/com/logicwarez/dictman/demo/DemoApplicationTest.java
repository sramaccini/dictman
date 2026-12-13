package com.logicwarez.dictman.demo;

import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.Entry;

import static org.assertj.core.api.Assertions.assertThat;

/** The demo starts on PostgreSQL with the local cache and serves the seeded data. Without Docker it is skipped. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"dictman.cache.type=local", "spring.data.redis.repositories.enabled=false",
        "spring.autoconfigure.exclude=org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration"})
class DemoApplicationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    @Autowired
    Dictionaries dictionaries;

    @Test
    void seededDictionaries() {
        assertThat(dictionaries.decode("order.status", "SHIPPED", Locale.ITALIAN)).contains("Spedito");
        assertThat(dictionaries.children("region", "LOM", "province")).extracting(Entry::code)
                .containsExactly("BG", "MI");
        assertThat(dictionaries.translate("order.status-sap", "CLOSED")).contains("0090");
    }
}
