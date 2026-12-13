package com.logicwarez.dictman;

import org.junit.jupiter.api.Test;

import com.logicwarez.dictman.spi.AuditRecord;
import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.support.TransactionRunner;
import com.logicwarez.dictman.testing.DictmanContractTest;
import com.logicwarez.dictman.testing.InMemoryDictionaryStore;

import static org.assertj.core.api.Assertions.assertThat;

/** The contract on the in-memory store, plus what only this store lets us observe (audit, loads). */
class InMemoryContractTest extends DictmanContractTest {

    private final InMemoryDictionaryStore store = new InMemoryDictionaryStore();

    @Override
    protected DictionaryStore store() {
        return store;
    }

    @Override
    protected TransactionRunner transactions() {
        return TransactionRunner.none();
    }

    @Override
    protected boolean transactional() {
        return false;
    }

    @Test
    void readsAreServedFromTheCache() {
        String d = code("cached");
        admin.create(NewDictionary.of(d, "Cached"));
        admin.addEntry(d, NewEntry.of("A", "a"));
        long before = store.entryReads();
        for (int i = 0; i < 100; i++) {
            dictionaries.decode(d, "A");
            dictionaries.entries(d);
        }
        assertThat(store.entryReads() - before).as("one load for 200 reads").isEqualTo(1);
        admin.addEntry(d, NewEntry.of("B", "b"));
        dictionaries.decode(d, "B");
        assertThat(store.entryReads() - before).as("reloaded once after the write").isEqualTo(2);
    }

    @Test
    void writesAreAudited() {
        String d = code("audited");
        admin.create(NewDictionary.of(d, "Audited"));
        admin.forTenant("acme").addEntry(d, NewEntry.of("A", "a"));
        assertThat(store.auditLog()).extracting(AuditRecord::objectCode, AuditRecord::action, AuditRecord::tenant,
                        AuditRecord::actor)
                .contains(org.assertj.core.groups.Tuple.tuple(d, "create", null, "tester"),
                        org.assertj.core.groups.Tuple.tuple(d + "/A", "create", "acme", "tester"));
    }
}
