package com.logicwarez.dictman;

/** The expected version does not match the stored one: someone else changed the object. */
public class VersionConflictException extends DictmanException {

    public VersionConflictException(String what, long expected, long actual) {
        super("Version conflict on " + what + ": expected " + expected + ", found " + actual);
    }

    @Override
    public Kind kind() {
        return Kind.CONFLICT;
    }
}
