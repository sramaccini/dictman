package com.logicwarez.dictman;

/** The mapping does not exist. */
public class MappingNotFoundException extends DictmanException {

    public MappingNotFoundException(String mapping) {
        super("Mapping not found: " + mapping);
    }

    @Override
    public Kind kind() {
        return Kind.NOT_FOUND;
    }
}
