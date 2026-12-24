package com.filza.semantic;

/**
 * Thrown when a parsed FSQL statement fails semantic validation.
 */
public class SemanticException extends RuntimeException {
    public SemanticException(String message) {
        super(message);
    }
}
