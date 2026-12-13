package com.logicwarez.dictman;

import java.util.List;

/** {@link Dictionaries#reverse} found more than one source for the target code; use {@code reverseAll}. */
public class AmbiguousMappingException extends DictmanException {

    private final List<String> sources;

    public AmbiguousMappingException(String mapping, String target, List<String> sources) {
        super("Ambiguous reverse mapping in " + mapping + ": '" + target + "' comes from " + sources);
        this.sources = List.copyOf(sources);
    }

    public List<String> sources() {
        return sources;
    }

    @Override
    public Kind kind() {
        return Kind.CONFLICT;
    }
}
