package com.logicwarez.dictman;

/** Outcome of an import: rows inserted, updated, deleted and left unchanged. */
public record ImportResult(int inserted, int updated, int deleted, int unchanged) {
}
