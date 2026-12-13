package com.logicwarez.dictman;

import java.time.Instant;

/**
 * Definition of a dictionary. Dictionaries are always global: tenants override entries, not dictionaries.
 *
 * @param code             stable identifier, {@code ^[a-z][a-z0-9_.-]{0,63}$} (e.g. {@code order.status})
 * @param name             name shown in administration screens
 * @param description      optional free text
 * @param parentDictionary optional dictionary holding the parents of this dictionary's entries
 *                         (e.g. {@code province} → {@code region}); {@code null}: parents in the same dictionary
 * @param revision         global revision, a new value from a shared sequence at every global write on the
 *                         dictionary or its entries
 * @param version          optimistic locking of the definition
 */
public record Dictionary(String code, String name, String description, String parentDictionary, long revision,
                         long version, Instant createdAt, String createdBy, Instant updatedAt, String updatedBy) {
}
