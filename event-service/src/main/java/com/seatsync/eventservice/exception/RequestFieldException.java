package com.seatsync.eventservice.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class RequestFieldException extends ResponseStatusException {
    private final String field;

    public RequestFieldException(HttpStatus status, String field, String message) {
        super(status, message);
        this.field = field;
    }

    public String getField() { return field; }
}
