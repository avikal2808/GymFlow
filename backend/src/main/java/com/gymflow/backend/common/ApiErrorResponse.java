package com.gymflow.backend.common;

import java.time.Instant;
import java.util.List;

/** Stable RFC 7807-inspired error envelope returned for every failed request. */
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        String requestId,
        List<FieldViolation> details
) {
}
