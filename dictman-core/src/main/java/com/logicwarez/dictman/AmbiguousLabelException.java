package com.logicwarez.dictman;

import java.util.List;

/** {@link Dictionaries#encode} found more than one entry with the same description. */
public class AmbiguousLabelException extends DictmanException {

    private final List<String> codes;

    public AmbiguousLabelException(String dictionary, String label, List<String> codes) {
        super("Ambiguous label in " + dictionary + ": '" + label + "' matches " + codes);
        this.codes = List.copyOf(codes);
    }

    public List<String> codes() {
        return codes;
    }

    @Override
    public Kind kind() {
        return Kind.CONFLICT;
    }
}
