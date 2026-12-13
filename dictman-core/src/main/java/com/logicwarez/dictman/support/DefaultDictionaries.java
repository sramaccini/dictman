package com.logicwarez.dictman.support;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.i18n.LocaleContextHolder;

import com.logicwarez.dictman.AmbiguousLabelException;
import com.logicwarez.dictman.AmbiguousMappingException;
import com.logicwarez.dictman.Dictionaries;
import com.logicwarez.dictman.DictionarySnapshot;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.EntryFilter;
import com.logicwarez.dictman.MappingSnapshot;
import com.logicwarez.dictman.spi.CacheKey;
import com.logicwarez.dictman.spi.DictionaryCache;
import com.logicwarez.dictman.spi.TenantResolver;

/** {@link Dictionaries} served from the {@link DictionaryCache}, loading whole snapshots on a miss. */
public class DefaultDictionaries implements Dictionaries {

    private final SnapshotLoader loader;
    private final DictionaryCache cache;
    private final TenantScope scope;
    private final Clock clock;
    private final boolean useContextLocale;

    /**
     * @param useContextLocale reads without a locale use {@link LocaleContextHolder}; false: the default label
     */
    public DefaultDictionaries(SnapshotLoader loader, DictionaryCache cache, TenantResolver tenantResolver,
                               boolean tenantsEnabled, Clock clock, boolean useContextLocale) {
        this(loader, cache, TenantScope.resolving(tenantsEnabled, tenantResolver), clock, useContextLocale);
    }

    private DefaultDictionaries(SnapshotLoader loader, DictionaryCache cache, TenantScope scope, Clock clock,
                                boolean useContextLocale) {
        this.loader = loader;
        this.cache = cache;
        this.scope = scope;
        this.clock = clock;
        this.useContextLocale = useContextLocale;
    }

    @Override
    public Dictionaries forTenant(String tenant) {
        return new DefaultDictionaries(loader, cache, scope.fixedTo(tenant), clock, useContextLocale);
    }

    private Locale defaultLocale() {
        return useContextLocale ? LocaleContextHolder.getLocale() : null;
    }

    @Override
    public DictionarySnapshot snapshot(String dictionary) {
        return cache.get(CacheKey.dictionary(scope.current(), dictionary), loader::loadDictionary);
    }

    @Override
    public MappingSnapshot mappingSnapshot(String mapping) {
        return cache.get(CacheKey.mapping(scope.current(), mapping), loader::loadMapping);
    }

    @Override
    public Optional<Entry> entry(String dictionary, String code) {
        return code == null ? Optional.empty() : snapshot(dictionary).entry(code);
    }

    @Override
    public Optional<String> decode(String dictionary, String code) {
        return decode(dictionary, code, defaultLocale());
    }

    @Override
    public Optional<String> decode(String dictionary, String code, Locale locale) {
        return entry(dictionary, code).map(e -> e.label(locale));
    }

    @Override
    public Optional<String> encode(String dictionary, String label) {
        return encode(dictionary, label, defaultLocale());
    }

    @Override
    public Optional<String> encode(String dictionary, String label, Locale locale) {
        if (label == null || label.isBlank()) {
            return Optional.empty();
        }
        List<Entry> matches = snapshot(dictionary).byLabel(label, locale);
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        LocalDate today = today();
        List<Entry> current = matches.stream().filter(e -> e.active() && e.validAt(today)).toList();
        List<Entry> chosen = current.isEmpty() ? matches : current;
        if (chosen.size() > 1) {
            throw new AmbiguousLabelException(dictionary, label, chosen.stream().map(Entry::code).toList());
        }
        return Optional.of(chosen.getFirst().code());
    }

    @Override
    public List<Entry> entries(String dictionary) {
        return entries(dictionary, EntryFilter.current());
    }

    @Override
    public List<Entry> entries(String dictionary, EntryFilter filter) {
        DictionarySnapshot snapshot = snapshot(dictionary);
        List<Entry> source = filter.parentCode() == null ? snapshot.entries() : snapshot.childrenOf(filter.parentCode());
        LocalDate day = filter.at() != null ? filter.at() : today();
        return source.stream()
                .filter(e -> filter.includeInactive() || e.active())
                .filter(e -> filter.anyValidity() || e.validAt(day))
                .toList();
    }

    @Override
    public boolean isValid(String dictionary, String code) {
        return entry(dictionary, code).filter(e -> e.active() && e.validAt(today())).isPresent();
    }

    @Override
    public Optional<Entry> parent(String dictionary, String code) {
        DictionarySnapshot snapshot = snapshot(dictionary);
        Optional<Entry> entry = code == null ? Optional.empty() : snapshot.entry(code);
        if (entry.isEmpty() || entry.get().parentCode() == null) {
            return Optional.empty();
        }
        DictionarySnapshot parents = snapshot.parentDictionary() == null ? snapshot
                : snapshot(snapshot.parentDictionary());
        return parents.entry(entry.get().parentCode());
    }

    @Override
    public List<Entry> children(String dictionary, String code) {
        return snapshot(dictionary).childrenOf(code);
    }

    @Override
    public List<Entry> children(String dictionary, String code, String childDictionary) {
        DictionarySnapshot children = snapshot(childDictionary);
        String parentOfChildren = children.parentDictionary() == null ? childDictionary : children.parentDictionary();
        return parentOfChildren.equals(dictionary) ? children.childrenOf(code) : List.of();
    }

    @Override
    public List<Entry> ancestors(String dictionary, String code) {
        List<Entry> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String currentDictionary = dictionary;
        String currentCode = code;
        while (true) {
            Optional<Entry> parent = parent(currentDictionary, currentCode);
            if (parent.isEmpty()) {
                return result;
            }
            String parentDictionary = Optional.ofNullable(snapshot(currentDictionary).parentDictionary())
                    .orElse(currentDictionary);
            if (!seen.add(parentDictionary + "/" + parent.get().code())) {
                // Cycles are refused on write; a guard against inconsistent data written outside dictman
                return result;
            }
            result.add(parent.get());
            currentDictionary = parentDictionary;
            currentCode = parent.get().code();
        }
    }

    @Override
    public Optional<String> translate(String mapping, String sourceCode) {
        return sourceCode == null ? Optional.empty() : mappingSnapshot(mapping).translate(sourceCode);
    }

    @Override
    public Optional<String> reverse(String mapping, String targetCode) {
        List<String> sources = reverseAll(mapping, targetCode);
        if (sources.size() > 1) {
            throw new AmbiguousMappingException(mapping, targetCode, sources);
        }
        return sources.stream().findFirst();
    }

    @Override
    public List<String> reverseAll(String mapping, String targetCode) {
        return targetCode == null ? List.of() : mappingSnapshot(mapping).sourcesOf(targetCode);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
