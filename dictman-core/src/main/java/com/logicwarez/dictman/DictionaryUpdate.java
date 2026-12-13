package com.logicwarez.dictman;

/**
 * New definition of a dictionary (all fields are replaced). The parent dictionary can change only while no entry
 * has a parent code.
 */
public record DictionaryUpdate(String name, String description, String parentDictionary) {
}
