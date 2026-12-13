package com.logicwarez.dictman;

import java.time.LocalDate;

/**
 * Selection of entries for {@link Dictionaries#entries(String, EntryFilter)}.
 *
 * @param includeInactive also entries with {@code active = false}
 * @param anyValidity     ignore validity dates
 * @param at              day for the validity check; {@code null}: today
 * @param parentCode      only the children of this entry; {@code null}: no filter
 */
public record EntryFilter(boolean includeInactive, boolean anyValidity, LocalDate at, String parentCode) {

    /** Active entries valid today (the default of {@link Dictionaries#entries(String)}). */
    public static EntryFilter current() {
        return new EntryFilter(false, false, null, null);
    }

    /** Every entry, active or not, whatever its validity. */
    public static EntryFilter all() {
        return new EntryFilter(true, true, null, null);
    }

    /** Active entries valid on the given day. */
    public static EntryFilter at(LocalDate day) {
        return new EntryFilter(false, false, day, null);
    }

    public EntryFilter withInactive() {
        return new EntryFilter(true, anyValidity, at, parentCode);
    }

    public EntryFilter withParent(String parentCode) {
        return new EntryFilter(includeInactive, anyValidity, at, parentCode);
    }
}
