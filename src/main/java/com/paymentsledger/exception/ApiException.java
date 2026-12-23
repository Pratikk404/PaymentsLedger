package com.paymentsledger.exception;

import java.net.URI;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {

    public static final URI IDEMPOTENCY_DOC =
            URI.create("https://github.com/Pratikk404/PaymentsLedger/blob/main/docs/idempotency.md");

    private final HttpStatus status;
    private final String title;
    private final URI type;

    public ApiException(HttpStatus status, String title, String detail) {
        this(status, title, detail, null);
    }

    public ApiException(HttpStatus status, String title, String detail, URI type) {
        super(detail);
        this.status = status;
        this.title = title;
        this.type = type;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }

    public URI type() {
        return type;
    }

    public static ApiException missingIdempotencyKey() {
        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "Idempotency-Key is missing",
                "This operation requires the Idempotency-Key header.",
                IDEMPOTENCY_DOC);
    }

    public static ApiException invalidIdempotencyKey(String detail) {
        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "Idempotency-Key is invalid",
                detail,
                IDEMPOTENCY_DOC);
    }

    public static ApiException idempotencyKeyReuse() {
        return new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "Idempotency-Key is already used",
                "This Idempotency-Key was already used with a different request payload.",
                IDEMPOTENCY_DOC);
    }

    public static ApiException idempotencyInProgress() {
        return new ApiException(
                HttpStatus.CONFLICT,
                "A request is outstanding for this Idempotency-Key",
                "A request with the same Idempotency-Key is still being processed.",
                IDEMPOTENCY_DOC);
    }

    public static ApiException badRequest(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "Bad Request", detail);
    }

    public static ApiException notFound(String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, "Not Found", detail);
    }

    public static ApiException unprocessable(String title, String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, title, detail);
    }

    public static ApiException conflict(String title, String detail) {
        return new ApiException(HttpStatus.CONFLICT, title, detail);
    }
}
