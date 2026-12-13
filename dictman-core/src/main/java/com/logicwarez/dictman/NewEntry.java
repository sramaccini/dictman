package com.logicwarez.dictman;

/**
 * Entry to add to a dictionary.
 *
 * @param code   code of the entry: {@code ^[A-Za-z0-9_][A-Za-z0-9_.:+-]{0,99}$}
 * @param values the other fields
 */
public record NewEntry(String code, EntryValues values) {

    /** Active entry with only a default label. */
    public static NewEntry of(String code, String label) {
        return new NewEntry(code, EntryValues.of(label));
    }
}
