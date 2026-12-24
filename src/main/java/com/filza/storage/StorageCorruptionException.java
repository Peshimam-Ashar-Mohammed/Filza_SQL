package com.filza.storage;

/**
 * Thrown when a database file fails magic-number, version, bounds, or CRC32 integrity checks.
 */
public class StorageCorruptionException extends StorageException {
    public StorageCorruptionException(String message) {
        super(message);
    }
}
