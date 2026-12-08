package edu.umbc.retrieveressentials.controller;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class UploadErrorHandler {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> status(ResponseStatusException e) {
        String message = switch (e.getStatusCode().value()) {
            case 401 -> "Authentication required";
            case 403 -> "Access denied";
            case 400 -> e.getReason() == null ? "Invalid request" : e.getReason();
            case 413 -> "CSV exceeds 10 MB";
            default -> "Request could not be completed";
        };
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("status", "error", "message", message));
    }
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String,String>> malformed() { return ResponseEntity.badRequest().body(Map.of("message","Invalid request body")); }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    public ResponseEntity<Map<String,String>> database() { return ResponseEntity.status(500).body(Map.of("message","Request could not be completed")); }
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Map<String,String>> missing() {
        return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "CSV file is required"));
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String,String>> oversized() {
        return ResponseEntity.status(413).body(Map.of("status", "error", "message", "CSV exceeds 10 MB"));
    }
}
