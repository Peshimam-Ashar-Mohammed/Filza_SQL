package com.filza.engine;

import com.filza.storage.StorageException;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Process-level exclusive lock on a FilzaDB data directory ({@code .filzadb.lock}).
 * <p>
 * Prevents two FilzaDB processes (or two engine instances in the same JVM) from
 * concurrently opening and mutating the same single-writer data directory.
 * </p>
 */
public final class DatabaseLock implements Closeable {

    private final Path lockFile;
    private FileChannel channel;
    private FileLock lock;

    private DatabaseLock(Path lockFile, FileChannel channel, FileLock lock) {
        this.lockFile = lockFile;
        this.channel = channel;
        this.lock = lock;
    }

    public static DatabaseLock acquire(Path dataDirectory) {
        try {
            Files.createDirectories(dataDirectory);
            Path lockPath = dataDirectory.resolve(".filzadb.lock");
            FileChannel ch = FileChannel.open(lockPath,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE);
            try {
                FileLock fl = ch.tryLock();
                if (fl == null) {
                    ch.close();
                    throw new StorageException("Database directory is already locked by another FilzaDB process: "
                            + dataDirectory.toAbsolutePath().normalize());
                }
                return new DatabaseLock(lockPath, ch, fl);
            } catch (OverlappingFileLockException e) {
                ch.close();
                throw new StorageException("Database directory is already open by another FilzaDB instance in this process: "
                        + dataDirectory.toAbsolutePath().normalize(), e);
            }
        } catch (IOException e) {
            throw new StorageException("Failed to acquire database lock in " + dataDirectory, e);
        }
    }

    public Path getLockFile() {
        return lockFile;
    }

    @Override
    public void close() {
        IOException firstError = null;
        if (lock != null && lock.isValid()) {
            try {
                lock.release();
            } catch (IOException e) {
                firstError = e;
            }
        }
        lock = null;
        if (channel != null && channel.isOpen()) {
            try {
                channel.close();
            } catch (IOException e) {
                if (firstError == null) {
                    firstError = e;
                }
            }
        }
        channel = null;
        if (firstError != null) {
            throw new StorageException("Failed to release database lock: " + lockFile, firstError);
        }
    }
}
