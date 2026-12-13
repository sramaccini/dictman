package com.logicwarez.dictman;

/** Base class of the dictman exceptions; {@link #kind()} drives the HTTP status of the REST API. */
public abstract class DictmanException extends RuntimeException {

    /** Error category: NOT_FOUND (404), CONFLICT (409), INVALID (400). */
    public enum Kind { NOT_FOUND, CONFLICT, INVALID }

    protected DictmanException(String message) {
        super(message);
    }

    public abstract Kind kind();
}
