package com.logicwarez.dictman;

/** How an import treats the rows that are not in the imported list. */
public enum ImportMode {
    /** Adds new rows and updates existing ones; other rows stay. */
    MERGE,
    /** Like MERGE, then deletes the rows (of the same tenant) that are not in the list. */
    REPLACE
}
