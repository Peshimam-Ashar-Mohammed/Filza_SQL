package com.filza.storage.codec;

import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.DataType;
import com.filza.catalog.TableMetadata;
import com.filza.storage.StorageCorruptionException;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Schema-aware binary record codec using {@link ByteBuffer}.
 * <p>
 * Binary layout:
 * <pre>
 *   [8 bytes] rowId (signed long)
 *   [N bytes] null bitmap, N = ceil(columnCount / 8)
 *   [...]     non-null column payloads in schema order:
 *               INT:     4 bytes signed big-endian int
 *               BIGINT:  8 bytes signed big-endian long
 *               DECIMAL: 8 bytes IEEE-754 double
 *               BOOLEAN: 1 byte (0 or 1)
 *               TEXT:    4 bytes UTF-8 byte length + UTF-8 bytes
 * </pre>
 * </p>
 */
public final class RecordCodec {

    private RecordCodec() {
    }

    public static byte[] encode(TableMetadata schema, long rowId, Object[] values) {
        List<ColumnMetadata> columns = schema.getColumns();
        if (values.length != columns.size()) {
            throw new IllegalArgumentException("Expected " + columns.size() + " column values, got " + values.length);
        }

        int bitmapBytes = (columns.size() + 7) / 8;
        byte[] nullBitmap = new byte[bitmapBytes];
        byte[][] encodedTexts = new byte[columns.size()][];
        int totalSize = 8 + bitmapBytes;

        for (int i = 0; i < columns.size(); i++) {
            Object raw = values[i];
            if (raw == null) {
                nullBitmap[i / 8] |= (byte) (1 << (i % 8));
                continue;
            }
            DataType type = columns.get(i).type();
            Object val = type.coerce(raw, columns.get(i).name());
            totalSize += switch (type) {
                case INT -> 4;
                case BIGINT -> 8;
                case DECIMAL -> 8;
                case BOOLEAN -> 1;
                case TEXT -> {
                    byte[] utf8 = ((String) val).getBytes(StandardCharsets.UTF_8);
                    encodedTexts[i] = utf8;
                    yield 4 + utf8.length;
                }
            };
        }

        ByteBuffer buf = ByteBuffer.allocate(totalSize);
        buf.putLong(rowId);
        buf.put(nullBitmap);

        for (int i = 0; i < columns.size(); i++) {
            Object raw = values[i];
            if (raw == null) {
                continue;
            }
            DataType type = columns.get(i).type();
            Object val = type.coerce(raw, columns.get(i).name());
            switch (type) {
                case INT -> buf.putInt((Integer) val);
                case BIGINT -> buf.putLong((Long) val);
                case DECIMAL -> buf.putDouble((Double) val);
                case BOOLEAN -> buf.put((byte) ((Boolean) val ? 1 : 0));
                case TEXT -> {
                    byte[] utf8 = encodedTexts[i];
                    buf.putInt(utf8.length);
                    buf.put(utf8);
                }
            }
        }
        return buf.array();
    }

    public static DecodedRecord decode(TableMetadata schema, byte[] bytes) {
        List<ColumnMetadata> columns = schema.getColumns();
        int bitmapBytes = (columns.size() + 7) / 8;
        if (bytes.length < 8 + bitmapBytes) {
            throw new StorageCorruptionException("Truncated record payload (" + bytes.length + " bytes)");
        }

        ByteBuffer buf = ByteBuffer.wrap(bytes);
        long rowId = buf.getLong();
        byte[] nullBitmap = new byte[bitmapBytes];
        buf.get(nullBitmap);

        Object[] values = new Object[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            boolean isNull = (nullBitmap[i / 8] & (1 << (i % 8))) != 0;
            if (isNull) {
                values[i] = null;
                continue;
            }
            DataType type = columns.get(i).type();
            values[i] = switch (type) {
                case INT -> {
                    requireRemaining(buf, 4, "INT");
                    yield buf.getInt();
                }
                case BIGINT -> {
                    requireRemaining(buf, 8, "BIGINT");
                    yield buf.getLong();
                }
                case DECIMAL -> {
                    requireRemaining(buf, 8, "DECIMAL");
                    yield buf.getDouble();
                }
                case BOOLEAN -> {
                    requireRemaining(buf, 1, "BOOLEAN");
                    yield buf.get() != 0;
                }
                case TEXT -> {
                    requireRemaining(buf, 4, "TEXT length");
                    int len = buf.getInt();
                    if (len < 0 || len > buf.remaining()) {
                        throw new StorageCorruptionException("Invalid TEXT length " + len + " in record");
                    }
                    byte[] utf8 = new byte[len];
                    buf.get(utf8);
                    yield new String(utf8, StandardCharsets.UTF_8);
                }
            };
        }
        if (buf.hasRemaining()) {
            throw new StorageCorruptionException("Unexpected " + buf.remaining() + " trailing byte(s) in record payload");
        }
        return new DecodedRecord(rowId, values);
    }

    private static void requireRemaining(ByteBuffer buf, int needed, String label) {
        if (buf.remaining() < needed) {
            throw new StorageCorruptionException("Truncated record while reading " + label);
        }
    }

    public record DecodedRecord(long rowId, Object[] values) {
    }
}
