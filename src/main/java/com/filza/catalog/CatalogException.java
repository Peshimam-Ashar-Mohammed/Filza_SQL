package com.filza.catalog;

/**
 * Thrown for catalog lookup, validation, or persistence errors.
 */
public class CatalogException extends RuntimeException {
    public CatalogException(String message) {
        super(message);
    }

    public CatalogException(String message, Throwable cause) {
        super(message, cause);
    }
}
