package com.logicwarez.dictman;

/** The entry does not exist in the dictionary (for the tenant, when given). */
public class EntryNotFoundException extends DictmanException {

    public EntryNotFoundException(String dictionary, String code) {
        super("Entry not found: " + dictionary + "/" + code);
    }

    @Override
    public Kind kind() {
        return Kind.NOT_FOUND;
    }
}
