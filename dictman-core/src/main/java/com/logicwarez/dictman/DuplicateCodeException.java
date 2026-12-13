package com.logicwarez.dictman;

/** A dictionary, mapping or entry with the same code already exists. */
public class DuplicateCodeException extends DictmanException {

    public DuplicateCodeException(String what) {
        super("Already exists: " + what);
    }

    @Override
    public Kind kind() {
        return Kind.CONFLICT;
    }
}
