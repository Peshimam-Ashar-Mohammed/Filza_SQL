package com.filza.storage.codec;

import com.filza.storage.StorageCorruptionException;
import com.filza.storage.StorageException;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared safe binary I/O, atomic fsync file replacement, and identifier/path validation helpers.
 */
public final class BinaryIo {

    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");
    private static final int MAX_IDENTIFIER_LENGTH = 64;
    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private BinaryIo() {
    }

    public static int readBoundedCount(DataInputStream in, int maxCount, String label) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > maxCount) {
            throw new StorageCorruptionException("Corrupt " + label + " count: " + count + " (max " + maxCount + ")");
        }
        return count;
    }

    public static byte[] readBoundedBytes(DataInputStream in, int maxBytes, String label) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > maxBytes) {
            throw new StorageCorruptionException("Corrupt " + label + " length: " + len + " (max " + maxBytes + ")");
        }
        byte[] bytes = in.readNBytes(len);
        if (bytes.length != len) {
            throw new StorageCorruptionException("Truncated " + label + ": expected " + len + " bytes, got " + bytes.length);
        }
        return bytes;
    }

    public static String readBoundedString(DataInputStream in, int maxBytes, String label) throws IOException {
        return new String(readBoundedBytes(in, maxBytes, label), StandardCharsets.UTF_8);
    }

    public static void verifyNoTrailingBytes(DataInputStream in, String label) throws IOException {
        if (in.read() != -1) {
            throw new StorageCorruptionException("Unexpected trailing bytes in " + label);
        }
    }

    /**
     * Reads an entire file only if its size does not exceed {@code maxFileBytes}.
     */
    public static byte[] readFileBounded(Path file, long maxFileBytes, String label) {
        try {
            long size = Files.size(file);
            if (size > maxFileBytes) {
                throw new StorageCorruptionException(label + " exceeds maximum allowed size (" + size + " > " + maxFileBytes + "): " + file);
            }
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new StorageException("Failed to read " + label + ": " + file, e);
        }
    }

    /**
     * Writes {@code content} to a sibling temp file, fsyncs it to disk with {@code force(true)},
     * and atomically replaces {@code target}. Falls back to non-atomic replace only if the
     * filesystem does not support {@code ATOMIC_MOVE}.
     */
    public static void writeAtomic(Path target, byte[] content) {
        try {
            Path parent = target.toAbsolutePath().normalize().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tempFile = target.resolveSibling(target.getFileName() + ".tmp");
            try (FileChannel channel = FileChannel.open(tempFile,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE)) {
                ByteBuffer buf = ByteBuffer.wrap(content);
                while (buf.hasRemaining()) {
                    channel.write(buf);
                }
                channel.force(true);
            }
            try {
                Files.move(tempFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new StorageException("Failed to atomically write file: " + target, e);
        }
    }

    /**
     * Validates that an identifier is safe as a database/table/index filename on Windows, Linux, and macOS.
     */
    public static String validateSafeIdentifier(String name, String kind) {
        if (name == null || name.isBlank()) {
            throw new StorageException("Invalid " + kind + " name: cannot be empty");
        }
        if (name.length() > MAX_IDENTIFIER_LENGTH) {
            throw new StorageException("Invalid " + kind + " name '" + name + "': exceeds max length " + MAX_IDENTIFIER_LENGTH);
        }
        if (!SAFE_IDENTIFIER.matcher(name).matches()) {
            throw new StorageException("Invalid " + kind + " name '" + name + "': only letters, digits, and '_' allowed (must start with letter or '_')");
        }
        if (WINDOWS_RESERVED_NAMES.contains(name.toUpperCase(Locale.ROOT))) {
            throw new StorageException("Invalid " + kind + " name '" + name + "': reserved operating system device name");
        }
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * Verifies {@code candidate} stays strictly inside {@code root}.
     */
    public static Path verifyContained(Path root, Path candidate) {
        Path normRoot = root.toAbsolutePath().normalize();
        Path normCandidate = candidate.toAbsolutePath().normalize();
        if (!normCandidate.startsWith(normRoot)) {
            throw new StorageException("Path traversal detected: " + candidate);
        }
        return normCandidate;
    }
}
