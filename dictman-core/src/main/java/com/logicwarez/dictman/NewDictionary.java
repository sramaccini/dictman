package com.logicwarez.dictman;

/**
 * Dictionary to create.
 *
 * @param code             {@code ^[a-z][a-z0-9_.-]{0,63}$}
 * @param name             not blank, at most 200 characters
 * @param description      optional
 * @param parentDictionary optional dictionary holding the parents of the entries
 */
public record NewDictionary(String code, String name, String description, String parentDictionary) {

    public static NewDictionary of(String code, String name) {
        return new NewDictionary(code, name, null, null);
    }
}
