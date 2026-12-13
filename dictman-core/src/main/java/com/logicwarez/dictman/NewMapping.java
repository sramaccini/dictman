package com.logicwarez.dictman;

/** Mapping to create; {@code source} and {@code target} must be different existing dictionaries. */
public record NewMapping(String code, String source, String target, String description) {

    public static NewMapping of(String code, String source, String target) {
        return new NewMapping(code, source, target, null);
    }
}
