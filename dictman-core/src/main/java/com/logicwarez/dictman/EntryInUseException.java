package com.logicwarez.dictman;

/** The object is still referenced (child entries, mappings, child dictionaries) and cannot be deleted or changed. */
public class EntryInUseException extends DictmanException {

    public EntryInUseException(String message) {
        super(message);
    }

    @Override
    public Kind kind() {
        return Kind.CONFLICT;
    }
}
