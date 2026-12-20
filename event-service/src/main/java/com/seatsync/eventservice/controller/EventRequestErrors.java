package com.seatsync.eventservice.controller;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.seatsync.eventservice.exception.RequestFieldException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice(assignableTypes = {EventController.class, VenueController.class})
public class EventRequestErrors {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> invalidFields(MethodArgumentNotValidException exception) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors()
                .forEach(field -> fields.putIfAbsent(field.getField(), field.getDefaultMessage()));
        return ResponseEntity.badRequest().body(new ErrorResponse("Check the highlighted fields.", fields));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> invalidJson(HttpMessageNotReadableException exception) {
        if (exception.getCause() instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            String field = mapping.getPath().get(0).getFieldName();
            if (field != null) {
                String message = switch (field) {
                    case "date" -> "Enter a valid date (YYYY-MM-DD).";
                    case "time" -> "Enter a valid UTC time (HH:MM).";
                    case "rows", "cols", "capacity", "venueId" -> "Enter a whole number within the allowed range.";
                    case "price" -> "Enter a valid USD amount.";
                    default -> "Enter a valid value.";
                };
                return ResponseEntity.badRequest().body(new ErrorResponse("Check the highlighted fields.", Map.of(field, message)));
            }
        }
        return ResponseEntity.badRequest().body(new ErrorResponse("Send a valid JSON request.", Map.of()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> requestError(ResponseStatusException exception) {
        String message = exception.getReason() == null ? "The request could not be completed." : exception.getReason();
        if (exception instanceof RequestFieldException fieldError) {
            return ResponseEntity.status(exception.getStatusCode())
                    .body(new ErrorResponse("Check the highlighted fields.", Map.of(fieldError.getField(), message)));
        }
        return ResponseEntity.status(exception.getStatusCode()).body(new ErrorResponse(message, Map.of()));
    }

    public record ErrorResponse(String error, Map<String, String> fields) {}
}
