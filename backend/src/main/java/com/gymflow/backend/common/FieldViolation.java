package com.gymflow.backend.common;

/** One field-level validation problem inside an error response. */
public record FieldViolation(String field, String message) {
}
