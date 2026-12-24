package com.filza.execution;

/**
 * Thrown when query execution fails at runtime (e.g., division by zero, constraint violation, invalid undo).
 */
public class ExecutionException extends RuntimeException {
    public ExecutionException(String message) {
        super(message);
    }

    public ExecutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
