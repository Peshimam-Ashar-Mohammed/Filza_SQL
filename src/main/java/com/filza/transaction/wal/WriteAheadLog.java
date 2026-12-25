package com.filza.transaction.wal;

import com.filza.storage.StorageCorruptionException;
import com.filza.storage.StorageException;
import com.filza.storage.StorageLimits;
import com.filza.storage.codec.BinaryIo;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Append-only binary Write-Ahead Log ({@code filza.wal}).
 * <p>
 * File header: magic {@code "FLZW"} (4B) + version {@code 1} (2B).
 * Each record: {@code [4B payloadLength][payload][4B CRC32]}.
 * Records are flushed with {@code FileChannel.force(true)} on commit/checkpoint.
 * </p>
 */
public class WriteAheadLog implements Closeable {

    private static final byte[] MAGIC = {'F', 'L', 'Z', 'W'};
    private static final short FORMAT_VERSION = 1;
    private static final int FILE_HEADER_SIZE = MAGIC.length + 2;

    private final Path path;
    private final StorageLimits limits;
    private FileChannel channel;
    private long nextLsn = 1L;
    private long nextTxId = 1L;

    public WriteAheadLog(Path dataDirectory) {
        this(dataDirectory, StorageLimits.defaults());
    }

    public WriteAheadLog(Path dataDirectory, StorageLimits limits) {
        this.path = dataDirectory.resolve("filza.wal");
        this.limits = limits;
        open();
    }

    public Path getPath() {
        return path;
    }

    private void open() {
        try {
            Files.createDirectories(path.getParent());
            boolean existed = Files.exists(path) && Files.size(path) > 0;
            this.channel = FileChannel.open(path,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
            if (!existed) {
                writeHeader();
            } else {
                verifyHeader();
                // Scan existing records to advance LSN & TX counters
                for (WalRecord r : readAllRecords()) {
                    if (r.lsn() >= nextLsn) {
                        nextLsn = r.lsn() + 1;
                    }
                    if (r.txId() >= nextTxId) {
                        nextTxId = r.txId() + 1;
                    }
                }
                channel.position(channel.size());
            }
        } catch (IOException e) {
            throw new StorageException("Failed to open WAL file: " + path, e);
        }
    }

    public synchronized long allocateTxId() {
        return nextTxId++;
    }

    public synchronized WalRecord append(
            long txId,
            WalRecord.OpType opType,
            String dbName,
            String tableName,
            long rowId,
            byte[] beforeImage,
            byte[] afterImage,
            boolean forceSync
    ) {
        WalRecord record = new WalRecord(nextLsn++, txId, opType, dbName, tableName, rowId, beforeImage, afterImage);
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(baos)) {
                out.writeLong(record.lsn());
                out.writeLong(record.txId());
                out.writeByte(record.opType().getCode());
                writeString(out, record.dbName());
                writeString(out, record.tableName());
                out.writeLong(record.rowId());
                out.writeInt(record.beforeImage().length);
                out.write(record.beforeImage());
                out.writeInt(record.afterImage().length);
                out.write(record.afterImage());
            }
            byte[] payload = baos.toByteArray();
            CRC32 crc = new CRC32();
            crc.update(payload);

            ByteBuffer frame = ByteBuffer.allocate(4 + payload.length + 4);
            frame.putInt(payload.length);
            frame.put(payload);
            frame.putInt((int) crc.getValue());
            frame.flip();

            long pos = channel.size();
            while (frame.hasRemaining()) {
                pos += channel.write(frame, pos);
            }
            channel.position(pos);
            if (forceSync) {
                channel.force(true);
            }
            return record;
        } catch (IOException e) {
            throw new StorageException("Failed to append WAL record", e);
        }
    }

    public synchronized List<WalRecord> readAllRecords() {
        List<WalRecord> records = new ArrayList<>();
        try {
            long fileSize = channel.size();
            if (fileSize < FILE_HEADER_SIZE) {
                throw new StorageCorruptionException("Truncated WAL header: " + path);
            }
            verifyHeader();
            long pos = FILE_HEADER_SIZE;
            while (pos + 4 <= fileSize) {
                ByteBuffer lenBuf = ByteBuffer.allocate(4);
                readFully(lenBuf, pos);
                lenBuf.flip();
                int payloadLen = lenBuf.getInt();
                if (payloadLen <= 0 || payloadLen > limits.maxPayloadBytes() || pos + 4L + payloadLen + 4L > fileSize) {
                    // Truncated or oversized tail record from a mid-write crash: stop cleanly at last valid boundary
                    if (payloadLen > limits.maxPayloadBytes()) {
                        throw new StorageCorruptionException("Corrupt WAL record payload length " + payloadLen + " at offset " + pos);
                    }
                    break;
                }
                ByteBuffer payloadBuf = ByteBuffer.allocate(payloadLen);
                readFully(payloadBuf, pos + 4);
                byte[] payload = payloadBuf.array();

                ByteBuffer crcBuf = ByteBuffer.allocate(4);
                readFully(crcBuf, pos + 4 + payloadLen);
                crcBuf.flip();
                long storedCrc = Integer.toUnsignedLong(crcBuf.getInt());

                CRC32 crc = new CRC32();
                crc.update(payload);
                if (crc.getValue() != storedCrc) {
                    throw new StorageCorruptionException("CRC32 mismatch in WAL record at offset " + pos);
                }

                records.add(decodeRecord(payload));
                pos += 4 + payloadLen + 4;
            }
            return records;
        } catch (IOException e) {
            throw new StorageException("Failed to read WAL records: " + path, e);
        }
    }

    public synchronized void truncateAfterCheckpoint() {
        try {
            channel.truncate(0);
            channel.position(0);
            writeHeader();
            channel.force(true);
        } catch (IOException e) {
            throw new StorageException("Failed to truncate WAL after checkpoint", e);
        }
    }

    private WalRecord decodeRecord(byte[] payload) throws IOException {
        try (var in = new java.io.DataInputStream(new java.io.ByteArrayInputStream(payload))) {
            long lsn = in.readLong();
            long txId = in.readLong();
            WalRecord.OpType op = WalRecord.OpType.fromCode(in.readByte());
            String dbName = readString(in);
            String tableName = readString(in);
            long rowId = in.readLong();
            byte[] before = BinaryIo.readBoundedBytes(in, limits.maxRecordBytes(), "WAL beforeImage");
            byte[] after = BinaryIo.readBoundedBytes(in, limits.maxRecordBytes(), "WAL afterImage");
            BinaryIo.verifyNoTrailingBytes(in, "WAL record payload");
            return new WalRecord(lsn, txId, op, dbName, tableName, rowId, before, after);
        } catch (IllegalArgumentException e) {
            throw new StorageCorruptionException("Invalid WAL record: " + e.getMessage());
        }
    }

    private void writeHeader() throws IOException {
        ByteBuffer hdr = ByteBuffer.allocate(FILE_HEADER_SIZE);
        hdr.put(MAGIC);
        hdr.putShort(FORMAT_VERSION);
        hdr.flip();
        long pos = 0;
        while (hdr.hasRemaining()) {
            pos += channel.write(hdr, pos);
        }
        channel.position(pos);
        channel.force(true);
    }

    private void verifyHeader() throws IOException {
        ByteBuffer hdr = ByteBuffer.allocate(FILE_HEADER_SIZE);
        readFully(hdr, 0);
        hdr.flip();
        byte[] magic = new byte[4];
        hdr.get(magic);
        for (int i = 0; i < MAGIC.length; i++) {
            if (magic[i] != MAGIC[i]) {
                throw new StorageCorruptionException("Invalid WAL magic bytes in " + path);
            }
        }
        short version = hdr.getShort();
        if (version != FORMAT_VERSION) {
            throw new StorageCorruptionException("Unsupported WAL version " + version + " in " + path);
        }
    }

    private void readFully(ByteBuffer buf, long pos) throws IOException {
        long p = pos;
        while (buf.hasRemaining()) {
            int n = channel.read(buf, p);
            if (n < 0) {
                throw new StorageCorruptionException("Unexpected EOF reading WAL at offset " + p);
            }
            p += n;
        }
    }

    private static void writeString(DataOutputStream out, String s) throws IOException {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private String readString(java.io.DataInputStream in) throws IOException {
        return BinaryIo.readBoundedString(in, limits.maxStringBytes(), "WAL string");
    }

    @Override
    public synchronized void close() {
        try {
            if (channel != null && channel.isOpen()) {
                channel.force(true);
                channel.close();
            }
        } catch (IOException e) {
            throw new StorageException("Failed to close WAL file: " + path, e);
        }
    }
}
