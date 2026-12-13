package com.logicwarez.dictman;

/** The dictionary does not exist. */
public class DictionaryNotFoundException extends DictmanException {

    public DictionaryNotFoundException(String dictionary) {
        super("Dictionary not found: " + dictionary);
    }

    @Override
    public Kind kind() {
        return Kind.NOT_FOUND;
    }
}
