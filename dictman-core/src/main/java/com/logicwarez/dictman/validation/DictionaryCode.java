package com.logicwarez.dictman.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * The annotated string is a code of the dictionary, active and valid today ({@code Dictionaries.isValid}), for the
 * current tenant. {@code null} is valid: combine with {@code @NotNull} when the code is required.
 *
 * <pre>{@code record OrderRequest(@DictionaryCode("order.status") String status) {}}</pre>
 */
@Documented
@Constraint(validatedBy = DictionaryCodeValidator.class)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT,
        ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface DictionaryCode {

    /** Dictionary code. */
    String value();

    String message() default "must be a valid code of dictionary {value}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
