package com.logicwarez.dictman;

/** The parent would make an entry (or a dictionary) its own ancestor. */
public class HierarchyCycleException extends DictmanException {

    public HierarchyCycleException(String message) {
        super(message);
    }

    @Override
    public Kind kind() {
        return Kind.INVALID;
    }
}
