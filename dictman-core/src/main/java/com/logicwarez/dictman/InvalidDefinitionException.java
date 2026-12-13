package com.logicwarez.dictman;

/** Invalid input: bad code, blank label, missing parent, wrong validity range, … */
public class InvalidDefinitionException extends DictmanException {

    public InvalidDefinitionException(String message) {
        super(message);
    }

    @Override
    public Kind kind() {
        return Kind.INVALID;
    }
}
