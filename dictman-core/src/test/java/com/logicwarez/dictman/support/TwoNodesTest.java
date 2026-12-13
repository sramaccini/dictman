package com.logicwarez.dictman.support;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.DictionaryAdmin;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.spi.Invalidation;
import com.logicwarez.dictman.spi.InvalidationBus;
import com.logicwarez.dictman.spi.TenantResolver;
import com.logicwarez.dictman.testing.InMemoryDictionaryStore;

import static org.assertj.core.api.Assertions.assertThat;

/** Two nodes sharing a store, each with its own local cache: the bus and the revision check keep them in step. */
class TwoNodesTest {

    /** In-process bus; can drop messages to simulate a disconnection. */
    static final class Bus implements InvalidationBus {
        final List<Consumer<Invalidation>> listeners = new ArrayList<>();
        boolean connected = true;

        @Override
        public void publish(Invalidation message) {
            if (connected) {
                listeners.forEach(l -> l.accept(message));
            }
        }

        @Override
        public void subscribe(Consumer<Invalidation> listener) {
            listeners.add(listener);
        }
    }

    record Node(Dictionaries dictionaries, DictionaryAdmin admin, CacheInvalidator invalidator) {
    }

    private final InMemoryDictionaryStore store = new InMemoryDictionaryStore();
    private final Bus bus = new Bus();

    private Node node(String id) {
        LocalDictionaryCache cache = new LocalDictionaryCache(100, null);
        CacheInvalidator invalidator = new CacheInvalidator(cache, bus, store, id);
        Clock clock = Clock.systemUTC();
        return new Node(new DefaultDictionaries(new SnapshotLoader(store), cache, TenantResolver.none(), true, clock,
                false),
                new DefaultDictionaryAdmin(store, invalidator, TransactionRunner.none(), TenantResolver.none(), true,
                        Optional::empty, e -> { }, clock),
                invalidator);
    }

    @Test
    void writeOnOneNodeIsSeenByTheOther() {
        Node a = node("a");
        Node b = node("b");
        a.admin().create(NewDictionary.of("color", "Colors"));
        a.admin().addEntry("color", NewEntry.of("R", "Red"));
        assertThat(b.dictionaries().decode("color", "R")).contains("Red");

        Entry red = a.dictionaries().entry("color", "R").orElseThrow();
        a.admin().updateEntry("color", "R", red.values().withLabel("Rosso"), red.version());
        assertThat(b.dictionaries().decode("color", "R")).contains("Rosso");

        a.admin().forTenant("acme").addEntry("color", NewEntry.of("R", "Crimson"));
        assertThat(b.dictionaries().forTenant("acme").decode("color", "R")).contains("Crimson");
    }

    @Test
    void revisionCheckCatchesLostMessages() {
        Node a = node("a");
        Node b = node("b");
        a.admin().create(NewDictionary.of("color", "Colors"));
        a.admin().addEntry("color", NewEntry.of("R", "Red"));
        assertThat(b.dictionaries().decode("color", "R")).contains("Red");

        bus.connected = false;
        Entry red = a.dictionaries().entry("color", "R").orElseThrow();
        a.admin().updateEntry("color", "R", red.values().withLabel("Rosso"), red.version());
        assertThat(b.dictionaries().decode("color", "R")).as("message lost").contains("Red");
        assertThat(b.invalidator().checkRevisions()).isEqualTo(1);
        assertThat(b.dictionaries().decode("color", "R")).contains("Rosso");
        assertThat(b.invalidator().checkRevisions()).isZero();
    }
}
