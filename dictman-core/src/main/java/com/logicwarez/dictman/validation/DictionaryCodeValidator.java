package com.logicwarez.dictman.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import com.logicwarez.dictman.Dictionaries;

/**
 * Validator of {@link DictionaryCode}. Created by Spring's validator factory, which injects {@link Dictionaries}.
 */
public class DictionaryCodeValidator implements ConstraintValidator<DictionaryCode, String> {

    private final Dictionaries dictionaries;
    private String dictionary;

    public DictionaryCodeValidator(Dictionaries dictionaries) {
        this.dictionaries = dictionaries;
    }

    @Override
    public void initialize(DictionaryCode annotation) {
        this.dictionary = annotation.value();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || dictionaries.isValid(dictionary, value);
    }
}
