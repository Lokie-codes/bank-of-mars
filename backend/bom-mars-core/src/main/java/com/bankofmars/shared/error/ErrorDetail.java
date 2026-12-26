package com.bankofmars.shared.error;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Objects;

/**
 * Field-level error detail matching OpenAPI {@code ErrorResponse.error.details[]}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorDetail(String field, String issue) {

    public ErrorDetail {
        Objects.requireNonNull(field, "field must not be null");
        Objects.requireNonNull(issue, "issue must not be null");
    }
}
