package com.logicwarez.dictman.support;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.logicwarez.dictman.EntryValues;
import com.logicwarez.dictman.InvalidDefinitionException;

/** Input rules shared by the write services. */
public final class Validation {

    /** Dictionary and mapping codes. */
    public static final Pattern DEFINITION_CODE = Pattern.compile("^[a-z][a-z0-9_.-]{0,63}$");
    /** Entry codes: safe in a URL path segment. */
    public static final Pattern ENTRY_CODE = Pattern.compile("^[A-Za-z0-9_][A-Za-z0-9_.:+-]{0,99}$");

    private static final int MAX_NAME = 200;
    private static final int MAX_DESCRIPTION = 2000;
    private static final int MAX_LABEL = 500;

    private Validation() {
    }

    public static void definitionCode(String what, String code) {
        if (code == null || !DEFINITION_CODE.matcher(code).matches()) {
            throw new InvalidDefinitionException("Invalid " + what + " code '" + code + "': expected "
                    + DEFINITION_CODE.pattern());
        }
    }

    public static void entryCode(String code) {
        if (code == null || !ENTRY_CODE.matcher(code).matches()) {
            throw new InvalidDefinitionException("Invalid entry code '" + code + "': expected " + ENTRY_CODE.pattern());
        }
    }

    public static void name(String name) {
        if (name == null || name.isBlank() || name.length() > MAX_NAME) {
            throw new InvalidDefinitionException("The name must be non-blank and at most " + MAX_NAME + " characters");
        }
    }

    public static void description(String description) {
        if (description != null && description.length() > MAX_DESCRIPTION) {
            throw new InvalidDefinitionException("The description is longer than " + MAX_DESCRIPTION + " characters");
        }
    }

    public static void values(EntryValues values) {
        if (values == null) {
            throw new InvalidDefinitionException("Missing entry values");
        }
        label("label", values.label());
        for (Map.Entry<String, String> l : values.labels().entrySet()) {
            languageTag(l.getKey());
            label("label[" + l.getKey() + "]", l.getValue());
        }
        if (values.parentCode() != null) {
            entryCode(values.parentCode());
        }
        for (String key : values.attributes().keySet()) {
            if (key == null || key.isBlank()) {
                throw new InvalidDefinitionException("Attribute names must not be blank");
            }
        }
        if (values.validFrom() != null && values.validTo() != null && !values.validFrom().isBefore(values.validTo())) {
            throw new InvalidDefinitionException("validFrom must be before validTo (validTo is exclusive)");
        }
    }

    private static void label(String field, String text) {
        if (text == null || text.isBlank() || text.length() > MAX_LABEL) {
            throw new InvalidDefinitionException("The " + field + " must be non-blank and at most " + MAX_LABEL
                    + " characters");
        }
    }

    /** A canonical BCP 47 tag: {@code it}, {@code en}, {@code pt-BR}. */
    public static void languageTag(String tag) {
        String canonical = tag == null ? "" : Locale.forLanguageTag(tag).toLanguageTag();
        if (tag == null || "und".equals(canonical) || !canonical.equals(tag)) {
            throw new InvalidDefinitionException("Invalid language tag '" + tag + "'"
                    + ("und".equals(canonical) ? "" : ", expected '" + canonical + "'"));
        }
    }
}
