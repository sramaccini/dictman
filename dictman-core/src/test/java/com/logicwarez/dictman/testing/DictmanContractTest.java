package com.logicwarez.dictman.testing;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.logicwarez.dictman.AmbiguousLabelException;
import com.logicwarez.dictman.AmbiguousMappingException;
import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.Dictionary;
import com.logicwarez.dictman.DictionaryAdmin;
import com.logicwarez.dictman.DictionaryChangedEvent;
import com.logicwarez.dictman.DictionaryNotFoundException;
import com.logicwarez.dictman.DictionaryUpdate;
import com.logicwarez.dictman.DuplicateCodeException;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.EntryFilter;
import com.logicwarez.dictman.EntryInUseException;
import com.logicwarez.dictman.EntryValues;
import com.logicwarez.dictman.HierarchyCycleException;
import com.logicwarez.dictman.ImportMode;
import com.logicwarez.dictman.ImportResult;
import com.logicwarez.dictman.InvalidDefinitionException;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.NewMapping;
import com.logicwarez.dictman.VersionConflictException;
import com.logicwarez.dictman.cache.LocalDictionaryCache;
import com.logicwarez.dictman.spi.AuditorResolver;
import com.logicwarez.dictman.spi.DictionaryStore;
import com.logicwarez.dictman.spi.InvalidationBus;
import com.logicwarez.dictman.spi.TenantResolver;
import com.logicwarez.dictman.support.CacheInvalidator;
import com.logicwarez.dictman.support.DefaultDictionaries;
import com.logicwarez.dictman.support.DefaultDictionaryAdmin;
import com.logicwarez.dictman.support.SnapshotLoader;
import com.logicwarez.dictman.support.TransactionRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Behaviour of dictman over a {@link DictionaryStore}: run on the in-memory store (dictman-core) and on PostgreSQL
 * (dictman-jdbc). Every test uses codes with a random suffix, so a shared database needs no cleanup.
 * "Today" is 15 June 2026; tenants are enabled.
 */
public abstract class DictmanContractTest {

    protected static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    protected Dictionaries dictionaries;
    protected DictionaryAdmin admin;
    protected final List<Object> events = new ArrayList<>();
    private String suffix;

    protected abstract DictionaryStore store();

    protected abstract TransactionRunner transactions();

    /** Whether a failed write is rolled back (false for the in-memory store). */
    protected boolean transactional() {
        return true;
    }

    @BeforeEach
    void services() {
        Clock clock = Clock.fixed(TODAY.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        LocalDictionaryCache cache = new LocalDictionaryCache(1000, null);
        CacheInvalidator invalidator = new CacheInvalidator(cache, InvalidationBus.none(), store(), "node-a");
        dictionaries = new DefaultDictionaries(new SnapshotLoader(store()), cache, TenantResolver.none(), true, clock,
                false);
        admin = new DefaultDictionaryAdmin(store(), invalidator, transactions(), TenantResolver.none(), true,
                () -> java.util.Optional.of("tester"), events::add, clock);
        suffix = UUID.randomUUID().toString().substring(0, 8);
    }

    /** Unique dictionary or mapping code for this test. */
    protected String code(String name) {
        return name + "-" + suffix;
    }

    private String statuses() {
        String d = code("status");
        admin.create(NewDictionary.of(d, "Order status"));
        admin.addEntry(d, new NewEntry("NEW", EntryValues.of("New").withLabel("it", "Nuovo").withSortOrder(1)));
        admin.addEntry(d, new NewEntry("SHIPPED", EntryValues.of("Shipped").withLabel("it", "Spedito")
                .withLabel("pt-BR", "Enviado").withSortOrder(2)));
        admin.addEntry(d, new NewEntry("CLOSED", EntryValues.of("Closed").withSortOrder(3).withActive(false)));
        return d;
    }

    // --- Lookup ---

    @Test
    void decodeEncodeAndList() {
        String d = statuses();
        assertThat(dictionaries.decode(d, "NEW")).contains("New");
        assertThat(dictionaries.decode(d, "CLOSED")).as("inactive entries still decode").contains("Closed");
        assertThat(dictionaries.decode(d, "NOPE")).isEmpty();
        assertThat(dictionaries.decodeOrCode(d, "NOPE")).isEqualTo("NOPE");
        assertThat(dictionaries.encode(d, "  shipped ")).contains("SHIPPED");
        assertThat(dictionaries.entries(d)).extracting(Entry::code).containsExactly("NEW", "SHIPPED");
        assertThat(dictionaries.entries(d, EntryFilter.all())).extracting(Entry::code)
                .containsExactly("NEW", "SHIPPED", "CLOSED");
        assertThat(dictionaries.isValid(d, "NEW")).isTrue();
        assertThat(dictionaries.isValid(d, "CLOSED")).isFalse();
        assertThat(dictionaries.isValid(d, "NOPE")).isFalse();
        assertThatThrownBy(() -> dictionaries.decode(code("missing"), "X"))
                .isInstanceOf(DictionaryNotFoundException.class);
    }

    @Test
    void localizedDescriptions() {
        String d = statuses();
        assertThat(dictionaries.decode(d, "SHIPPED", Locale.ITALIAN)).contains("Spedito");
        assertThat(dictionaries.decode(d, "SHIPPED", Locale.forLanguageTag("it-CH"))).contains("Spedito");
        assertThat(dictionaries.decode(d, "SHIPPED", Locale.forLanguageTag("pt-BR"))).contains("Enviado");
        assertThat(dictionaries.decode(d, "SHIPPED", Locale.GERMAN)).contains("Shipped");
        assertThat(dictionaries.encode(d, "spedito", Locale.ITALIAN)).contains("SHIPPED");
        assertThat(dictionaries.encode(d, "Shipped", Locale.ITALIAN)).as("falls back to the default labels")
                .contains("SHIPPED");
    }

    @Test
    void validityAndAmbiguousLabels() {
        String d = code("vat");
        admin.create(NewDictionary.of(d, "VAT rates"));
        admin.addEntry(d, new NewEntry("V20", EntryValues.of("Ordinary").withValidity(null, LocalDate.of(2013, 10, 1))));
        admin.addEntry(d, new NewEntry("V22", EntryValues.of("Ordinary").withValidity(LocalDate.of(2013, 10, 1), null)));
        assertThat(dictionaries.entries(d)).extracting(Entry::code).containsExactly("V22");
        assertThat(dictionaries.entries(d, EntryFilter.at(LocalDate.of(2012, 1, 1)))).extracting(Entry::code)
                .containsExactly("V20");
        assertThat(dictionaries.isValid(d, "V20")).isFalse();
        assertThat(dictionaries.encode(d, "ordinary")).as("the entry valid today wins").contains("V22");

        admin.addEntry(d, NewEntry.of("V22B", "Ordinary"));
        assertThatThrownBy(() -> dictionaries.encode(d, "Ordinary")).isInstanceOf(AmbiguousLabelException.class)
                .satisfies(e -> assertThat(((AmbiguousLabelException) e).codes()).containsExactly("V22", "V22B"));
    }

    @Test
    void writesAreVisibleAndVersioned() {
        String d = statuses();
        Entry shipped = dictionaries.entry(d, "SHIPPED").orElseThrow();
        assertThat(dictionaries.decode(d, "SHIPPED")).contains("Shipped");
        Entry updated = admin.updateEntry(d, "SHIPPED", shipped.values().withLabel("Dispatched"), shipped.version());
        assertThat(updated.version()).isEqualTo(shipped.version() + 1);
        assertThat(dictionaries.decode(d, "SHIPPED")).as("cache invalidated after the write").contains("Dispatched");
        assertThatThrownBy(() -> admin.updateEntry(d, "SHIPPED", shipped.values(), shipped.version()))
                .isInstanceOf(VersionConflictException.class);
        assertThatThrownBy(() -> admin.addEntry(d, NewEntry.of("NEW", "Again")))
                .isInstanceOf(DuplicateCodeException.class);
        admin.deleteEntry(d, "NEW");
        assertThat(dictionaries.decode(d, "NEW")).isEmpty();

        Dictionary def = admin.dictionary(d).orElseThrow();
        Dictionary renamed = admin.update(d, new DictionaryUpdate("Status", "desc", null), def.version());
        assertThat(renamed.name()).isEqualTo("Status");
        assertThat(renamed.revision()).isGreaterThan(def.revision());
        assertThat(events).hasOnlyElementsOfType(DictionaryChangedEvent.class).isNotEmpty();
    }

    @Test
    void invalidInput() {
        assertThatThrownBy(() -> admin.create(NewDictionary.of("Bad Code", "x")))
                .isInstanceOf(InvalidDefinitionException.class);
        String d = statuses();
        assertThatThrownBy(() -> admin.addEntry(d, NewEntry.of("a/b", "x"))).isInstanceOf(InvalidDefinitionException.class);
        assertThatThrownBy(() -> admin.addEntry(d, NewEntry.of("X", " "))).isInstanceOf(InvalidDefinitionException.class);
        assertThatThrownBy(() -> admin.addEntry(d, new NewEntry("X", EntryValues.of("x").withLabel("it_IT", "x"))))
                .isInstanceOf(InvalidDefinitionException.class);
        assertThatThrownBy(() -> admin.addEntry(d, new NewEntry("X", EntryValues.of("x")
                .withValidity(TODAY, TODAY)))).isInstanceOf(InvalidDefinitionException.class);
        assertThatThrownBy(() -> admin.create(NewDictionary.of(d, "dup"))).isInstanceOf(DuplicateCodeException.class);
    }

    @Test
    void deleteAndRecreate() {
        String d = statuses();
        assertThat(dictionaries.decode(d, "NEW")).contains("New");
        admin.delete(d);
        assertThatThrownBy(() -> dictionaries.decode(d, "NEW")).isInstanceOf(DictionaryNotFoundException.class);
        admin.create(NewDictionary.of(d, "Again"));
        admin.addEntry(d, NewEntry.of("NEW", "Brand new"));
        assertThat(dictionaries.decode(d, "NEW")).contains("Brand new");
    }

    // --- Hierarchies ---

    @Test
    void treeInOneDictionary() {
        String d = code("category");
        admin.create(NewDictionary.of(d, "Categories"));
        admin.addEntry(d, NewEntry.of("FOOD", "Food"));
        admin.addEntry(d, new NewEntry("FRUIT", EntryValues.of("Fruit").withParent("FOOD")));
        admin.addEntry(d, new NewEntry("APPLE", EntryValues.of("Apple").withParent("FRUIT")));
        assertThat(dictionaries.parent(d, "APPLE")).map(Entry::code).contains("FRUIT");
        assertThat(dictionaries.ancestors(d, "APPLE")).extracting(Entry::code).containsExactly("FRUIT", "FOOD");
        assertThat(dictionaries.children(d, "FOOD")).extracting(Entry::code).containsExactly("FRUIT");
        assertThat(dictionaries.entries(d, EntryFilter.current().withParent("FRUIT"))).extracting(Entry::code)
                .containsExactly("APPLE");

        Entry food = dictionaries.entry(d, "FOOD").orElseThrow();
        assertThatThrownBy(() -> admin.updateEntry(d, "FOOD", food.values().withParent("APPLE"), food.version()))
                .isInstanceOf(HierarchyCycleException.class);
        assertThatThrownBy(() -> admin.addEntry(d, new NewEntry("X", EntryValues.of("x").withParent("NOPE"))))
                .isInstanceOf(InvalidDefinitionException.class);
        assertThatThrownBy(() -> admin.deleteEntry(d, "FRUIT")).isInstanceOf(EntryInUseException.class);
        admin.deleteEntry(d, "APPLE");
        admin.deleteEntry(d, "FRUIT");
    }

    @Test
    void parentDictionary() {
        String region = code("region");
        String province = code("province");
        admin.create(NewDictionary.of(region, "Regions"));
        admin.create(new NewDictionary(province, "Provinces", null, region));
        admin.addEntry(region, NewEntry.of("LOM", "Lombardia"));
        admin.addEntry(region, NewEntry.of("LAZ", "Lazio"));
        admin.addEntry(province, new NewEntry("MI", EntryValues.of("Milano").withParent("LOM")));
        admin.addEntry(province, new NewEntry("BG", EntryValues.of("Bergamo").withParent("LOM")));
        admin.addEntry(province, new NewEntry("RM", EntryValues.of("Roma").withParent("LAZ")));

        assertThat(dictionaries.parent(province, "MI")).map(Entry::label).contains("Lombardia");
        assertThat(dictionaries.children(region, "LOM", province)).extracting(Entry::code).containsExactly("BG", "MI");
        assertThat(dictionaries.ancestors(province, "RM")).extracting(Entry::code).containsExactly("LAZ");
        assertThatThrownBy(() -> admin.addEntry(province, new NewEntry("XX", EntryValues.of("x").withParent("MI"))))
                .as("parent searched in the parent dictionary").isInstanceOf(InvalidDefinitionException.class);
        assertThatThrownBy(() -> admin.deleteEntry(region, "LAZ")).isInstanceOf(EntryInUseException.class);
        assertThatThrownBy(() -> admin.delete(region)).isInstanceOf(EntryInUseException.class);

        Dictionary p = admin.dictionary(province).orElseThrow();
        assertThatThrownBy(() -> admin.update(province, new DictionaryUpdate("P", null, null), p.version()))
                .isInstanceOf(EntryInUseException.class);
        Dictionary r = admin.dictionary(region).orElseThrow();
        assertThatThrownBy(() -> admin.update(region, new DictionaryUpdate("R", null, province), r.version()))
                .isInstanceOf(HierarchyCycleException.class);
    }

    // --- Tenants ---

    @Test
    void tenantOverrides() {
        String d = statuses();
        DictionaryAdmin acme = admin.forTenant("acme");
        Dictionaries acmeView = dictionaries.forTenant("acme");
        assertThat(acmeView.decode(d, "NEW")).as("global entries visible to the tenant").contains("New");

        acme.addEntry(d, new NewEntry("NEW", EntryValues.of("Fresh").withSortOrder(1)));
        acme.addEntry(d, new NewEntry("HOLD", EntryValues.of("On hold").withSortOrder(5)));
        acme.addEntry(d, new NewEntry("SHIPPED", EntryValues.of("Shipped").withActive(false)));
        assertThat(acmeView.decode(d, "NEW")).contains("Fresh");
        assertThat(acmeView.entries(d)).extracting(Entry::code).containsExactly("NEW", "HOLD");
        assertThat(dictionaries.decode(d, "NEW")).as("global view unchanged").contains("New");
        assertThat(dictionaries.decode(d, "HOLD")).isEmpty();
        assertThat(dictionaries.forTenant("other").decode(d, "NEW")).contains("New");
        assertThat(acme.ownEntries(d)).extracting(Entry::code).containsExactlyInAnyOrder("NEW", "HOLD", "SHIPPED");

        // A global write reaches the tenant's cached view
        Entry closed = dictionaries.entry(d, "CLOSED").orElseThrow();
        admin.updateEntry(d, "CLOSED", closed.values().withLabel("Done"), closed.version());
        assertThat(acmeView.decode(d, "CLOSED")).contains("Done");

        acme.deleteEntry(d, "NEW");
        assertThat(acmeView.decode(d, "NEW")).as("global entry back").contains("New");
        acme.deleteEntry(d, "HOLD");
        assertThat(acmeView.decode(d, "HOLD")).isEmpty();
    }

    // --- Code translation ---

    @Test
    void mappings() {
        String internal = statuses();
        String sap = code("sap");
        admin.create(NewDictionary.of(sap, "SAP status"));
        admin.addEntry(sap, NewEntry.of("0010", "Open"));
        admin.addEntry(sap, NewEntry.of("0090", "Closed"));
        String m = code("status-sap");
        admin.createMapping(NewMapping.of(m, internal, sap));
        admin.putMappingEntry(m, "NEW", "0010");
        admin.putMappingEntry(m, "SHIPPED", "0010");
        admin.putMappingEntry(m, "CLOSED", "0090");

        assertThat(dictionaries.translate(m, "NEW")).contains("0010");
        assertThat(dictionaries.translate(m, "NOPE")).isEmpty();
        assertThat(dictionaries.reverse(m, "0090")).contains("CLOSED");
        assertThat(dictionaries.reverseAll(m, "0010")).containsExactly("NEW", "SHIPPED");
        assertThatThrownBy(() -> dictionaries.reverse(m, "0010")).isInstanceOf(AmbiguousMappingException.class);

        assertThatThrownBy(() -> admin.putMappingEntry(m, "NOPE", "0010")).isInstanceOf(InvalidDefinitionException.class);
        assertThatThrownBy(() -> admin.putMappingEntry(m, "NEW", "9999")).isInstanceOf(InvalidDefinitionException.class);
        assertThatThrownBy(() -> admin.deleteEntry(sap, "0090")).isInstanceOf(EntryInUseException.class);
        assertThatThrownBy(() -> admin.deleteEntry(internal, "CLOSED")).isInstanceOf(EntryInUseException.class);
        assertThatThrownBy(() -> admin.delete(sap)).isInstanceOf(EntryInUseException.class);

        admin.forTenant("acme").putMappingEntry(m, "SHIPPED", "0090");
        assertThat(dictionaries.forTenant("acme").translate(m, "SHIPPED")).contains("0090");
        assertThat(dictionaries.translate(m, "SHIPPED")).contains("0010");

        assertThat(admin.removeMappingEntry(m, "SHIPPED")).isTrue();
        assertThat(dictionaries.reverse(m, "0010")).contains("NEW");
        admin.deleteMapping(m);
        admin.delete(sap);
    }

    // --- Imports ---

    @Test
    void importEntries() {
        String d = code("tree");
        admin.create(NewDictionary.of(d, "Tree"));
        ImportResult first = admin.importEntries(d, List.of(
                new NewEntry("B", EntryValues.of("Leaf").withParent("A")),
                NewEntry.of("A", "Root"),
                NewEntry.of("C", "Other")), ImportMode.MERGE);
        assertThat(first).isEqualTo(new ImportResult(3, 0, 0, 0));
        assertThat(dictionaries.parent(d, "B")).map(Entry::code).contains("A");

        ImportResult second = admin.importEntries(d, List.of(
                NewEntry.of("A", "Root"),
                new NewEntry("B", EntryValues.of("Leaf 2").withParent("A"))), ImportMode.REPLACE);
        assertThat(second).isEqualTo(new ImportResult(0, 1, 1, 1));
        assertThat(dictionaries.entries(d)).extracting(Entry::code).containsExactly("A", "B");

        String leaves = code("leaves");
        admin.create(new NewDictionary(leaves, "Leaves", null, d));
        admin.addEntry(leaves, new NewEntry("L", EntryValues.of("Leaf of A").withParent("A")));
        assertThatThrownBy(() -> admin.importEntries(d, List.of(NewEntry.of("C", "c")), ImportMode.REPLACE))
                .as("A still has a child in another dictionary").isInstanceOf(EntryInUseException.class);
        if (transactional()) {
            assertThat(admin.ownEntries(d)).as("failed import rolled back").extracting(Entry::code)
                    .containsExactlyInAnyOrder("A", "B");
        }
    }

    @Test
    void importMappingEntries() {
        String a = code("a");
        String b = code("b");
        admin.create(NewDictionary.of(a, "A"));
        admin.create(NewDictionary.of(b, "B"));
        admin.importEntries(a, List.of(NewEntry.of("1", "one"), NewEntry.of("2", "two")), ImportMode.MERGE);
        admin.importEntries(b, List.of(NewEntry.of("X", "ex"), NewEntry.of("Y", "why")), ImportMode.MERGE);
        String m = code("a-b");
        admin.createMapping(NewMapping.of(m, a, b));
        assertThat(admin.importMappingEntries(m, Map.of("1", "X", "2", "Y"), ImportMode.MERGE))
                .isEqualTo(new ImportResult(2, 0, 0, 0));
        assertThat(admin.importMappingEntries(m, Map.of("1", "Y"), ImportMode.REPLACE))
                .isEqualTo(new ImportResult(0, 1, 1, 0));
        assertThat(dictionaries.mappingSnapshot(m).pairs()).containsExactly(Map.entry("1", "Y"));
    }
}
