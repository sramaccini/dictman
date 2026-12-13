package com.logicwarez.dictman;

import java.time.Instant;

/**
 * Code translation between two dictionaries that describe the same concept in different systems, e.g.
 * {@code order.status} (internal codes) → {@code sap.order.status}. Defined one way, readable both ways: several
 * sources may point to the same target, a source has at most one target.
 *
 * @param code     identifier, same format as dictionary codes (e.g. {@code order.status-sap})
 * @param source   dictionary of the source codes
 * @param target   dictionary of the target codes
 * @param revision global revision, a new value at every global write
 * @param version  optimistic locking of the definition
 */
public record Mapping(String code, String source, String target, String description, long revision, long version,
                      Instant createdAt, String createdBy, Instant updatedAt, String updatedBy) {
}
