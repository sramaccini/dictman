package com.logicwarez.dictman;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Immutable view of a whole mapping for one tenant (global pairs merged with the tenant's overrides). */
public final class MappingSnapshot implements Snapshot {

    private final String code;
    private final String source;
    private final String target;
    private final String tenant;
    private final long globalRevision;
    private final long tenantRevision;
    private final Map<String, String> pairs;
    private final Map<String, List<String>> reverse;

    public MappingSnapshot(String code, String source, String target, String tenant, long globalRevision,
                           long tenantRevision, Map<String, String> mergedPairs) {
        this.code = code;
        this.source = source;
        this.target = target;
        this.tenant = tenant;
        this.globalRevision = globalRevision;
        this.tenantRevision = tenantRevision;
        this.pairs = Collections.unmodifiableMap(new TreeMap<>(mergedPairs));
        Map<String, List<String>> rev = new HashMap<>();
        this.pairs.forEach((s, t) -> rev.computeIfAbsent(t, k -> new ArrayList<>()).add(s));
        rev.replaceAll((k, v) -> List.copyOf(v));
        this.reverse = Map.copyOf(rev);
    }

    @Override
    public String code() {
        return code;
    }

    /** Dictionary of the source codes. */
    public String source() {
        return source;
    }

    /** Dictionary of the target codes. */
    public String target() {
        return target;
    }

    @Override
    public String tenant() {
        return tenant;
    }

    @Override
    public long globalRevision() {
        return globalRevision;
    }

    @Override
    public long tenantRevision() {
        return tenantRevision;
    }

    /** Source code → target code, sorted by source code. */
    public Map<String, String> pairs() {
        return pairs;
    }

    public Optional<String> translate(String sourceCode) {
        return Optional.ofNullable(pairs.get(sourceCode));
    }

    /** Source codes mapped to the target code, sorted. */
    public List<String> sourcesOf(String targetCode) {
        return reverse.getOrDefault(targetCode, List.of());
    }

    @Override
    public String toString() {
        return "MappingSnapshot[" + code + ", tenant=" + tenant + ", revision=" + revision() + ", pairs="
                + pairs.size() + "]";
    }
}
