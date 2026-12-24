package com.shourya.webhooks.endpoint;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/** A custom Bean Validation rule. {@link HttpUrlValidator} does the checking. */
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = HttpUrlValidator.class)
public @interface HttpUrl {

    String message() default "must be an absolute http or https URL";

    // Bean Validation requires these two on every constraint.
    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
