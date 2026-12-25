package com.filza.storage.page;

import com.filza.catalog.TableMetadata;
import com.filza.storage.StorageCorruptionException;
import com.filza.storage.StorageException;
import com.filza.storage.codec.RecordCodec;
import com.filza.storage.record.RecordId;
import com.filza.storage.record.StoredRecord;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.CRC32;

/**
 * Manages a single table's custom binary page file ({@code .fdt}).
 * <p>
 * Page 0 is the file header page:
 * <pre>
 *   0..3   magic = "FLZT"
 *   4..5   formatVersion = 1 (short)
 *   6..9   pageSize = 4096 (int)
 *   10..13 pageCount (int, including header page 0)
 *   14..21 nextRowId (long)
 *   22..25 headerCRC32 (int, over bytes 0..21)
 * </pre>
 * Pages 1..pageCount-1 are {@link SlottedPage} data pages.
 * </p>
 */
public class TableFile implements Closeable {

    private static final byte[] MAGIC = {'F', 'L', 'Z', 'T'};
    private static final short FORMAT_VERSION = 1;
    private static final int HEADER_CRC_OFFSET = 22;

    private final Path path;
    private final TableMetadata schema;
    private final FileChannel channel;
    private int pageCount;
    private long nextRowId;
    private long pagesRead;
    private long pagesWritten;

    public TableFile(Path path, TableMetadata schema) {
        this.path = path;
        this.schema = schema;
        try {
            Files.createDirectories(path.getParent());
            boolean existed = Files.exists(path) && Files.size(path) > 0;
            this.channel = FileChannel.open(path,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
            if (existed) {
                readHeader();
            } else {
                this.pageCount = 1;
                this.nextRowId = 1L;
                writeHeader();
                channel.force(true);
            }
        } catch (IOException e) {
            throw new StorageException("Failed to open table file: " + path, e);
        }
    }

    public Path getPath() {
        return path;
    }

    public TableMetadata getSchema() {
        return schema;
    }

    public int getPageCount() {
        return pageCount;
    }

    public long getNextRowId() {
        return nextRowId;
    }

    public long getPagesRead() {
        return pagesRead;
    }

    public long getPagesWritten() {
        return pagesWritten;
    }

    public void resetIoCounters() {
        pagesRead = 0;
        pagesWritten = 0;
    }

    public synchronized StoredRecord insert(Object[] values) {
        long rowId = nextRowId++;
        RecordId rid = insertEncoded(rowId, RecordCodec.encode(schema, rowId, values));
        writeHeader();
        return new StoredRecord(rowId, rid, values);
    }

    public synchronized StoredRecord insertWithRowId(long rowId, Object[] values) {
        if (rowId >= nextRowId) {
            nextRowId = rowId + 1;
        }
        RecordId rid = insertEncoded(rowId, RecordCodec.encode(schema, rowId, values));
        writeHeader();
        return new StoredRecord(rowId, rid, values);
    }

    public synchronized StoredRecord insertRawBytes(long rowId, byte[] encoded) {
        if (rowId >= nextRowId) {
            nextRowId = rowId + 1;
        }
        RecordId rid = insertEncoded(rowId, encoded);
        writeHeader();
        RecordCodec.DecodedRecord decoded = RecordCodec.decode(schema, encoded);
        return new StoredRecord(decoded.rowId(), rid, decoded.values());
    }

    private RecordId insertEncoded(long rowId, byte[] encoded) {
        // Try fitting into the last existing data page first
        if (pageCount > 1) {
            int lastPageId = pageCount - 1;
            SlottedPage lastPage = readPage(lastPageId);
            int slot = lastPage.insert(encoded);
            if (slot >= 0) {
                writePage(lastPage);
                return new RecordId(lastPageId, slot);
            }
        }
        // Otherwise allocate a new data page
        int newPageId = pageCount++;
        SlottedPage newPage = new SlottedPage(newPageId);
        int slot = newPage.insert(encoded);
        if (slot < 0) {
            throw new StorageException("Record too large to fit into a " + SlottedPage.PAGE_SIZE + "-byte page");
        }
        writePage(newPage);
        return new RecordId(newPageId, slot);
    }

    public synchronized Optional<StoredRecord> read(RecordId rid) {
        if (rid.pageId() < 1 || rid.pageId() >= pageCount) {
            return Optional.empty();
        }
        SlottedPage page = readPage(rid.pageId());
        byte[] bytes = page.read(rid.slotIndex());
        if (bytes == null) {
            return Optional.empty();
        }
        RecordCodec.DecodedRecord decoded = RecordCodec.decode(schema, bytes);
        return Optional.of(new StoredRecord(decoded.rowId(), rid, decoded.values()));
    }

    public synchronized Optional<StoredRecord> findByRowId(long rowId) {
        for (int pageId = 1; pageId < pageCount; pageId++) {
            SlottedPage page = readPage(pageId);
            int slotCount = page.getSlotCount();
            for (int slot = 0; slot < slotCount; slot++) {
                byte[] bytes = page.read(slot);
                if (bytes != null) {
                    RecordCodec.DecodedRecord decoded = RecordCodec.decode(schema, bytes);
                    if (decoded.rowId() == rowId) {
                        return Optional.of(new StoredRecord(decoded.rowId(), new RecordId(pageId, slot), decoded.values()));
                    }
                }
            }
        }
        return Optional.empty();
    }

    public synchronized RecordId update(RecordId rid, long rowId, Object[] newValues) {
        byte[] encoded = RecordCodec.encode(schema, rowId, newValues);
        SlottedPage page = readPage(rid.pageId());
        if (page.updateInPlace(rid.slotIndex(), encoded)) {
            writePage(page);
            return rid;
        }
        page.delete(rid.slotIndex());
        writePage(page);
        RecordId newRid = insertEncoded(rowId, encoded);
        writeHeader();
        return newRid;
    }

    public synchronized boolean delete(RecordId rid) {
        if (rid.pageId() < 1 || rid.pageId() >= pageCount) {
            return false;
        }
        SlottedPage page = readPage(rid.pageId());
        if (page.delete(rid.slotIndex())) {
            writePage(page);
            return true;
        }
        return false;
    }

    public synchronized boolean deleteByRowId(long rowId) {
        Optional<StoredRecord> found = findByRowId(rowId);
        if (found.isEmpty()) {
            return false;
        }
        return delete(found.get().getRecordId());
    }

    public synchronized List<StoredRecord> scanAll() {
        List<StoredRecord> rows = new ArrayList<>();
        for (int pageId = 1; pageId < pageCount; pageId++) {
            SlottedPage page = readPage(pageId);
            int slotCount = page.getSlotCount();
            for (int slot = 0; slot < slotCount; slot++) {
                byte[] bytes = page.read(slot);
                if (bytes != null) {
                    RecordCodec.DecodedRecord decoded = RecordCodec.decode(schema, bytes);
                    rows.add(new StoredRecord(decoded.rowId(), new RecordId(pageId, slot), decoded.values()));
                }
            }
        }
        return rows;
    }

    public synchronized void verifyIntegrity() {
        readHeader();
        for (int pageId = 1; pageId < pageCount; pageId++) {
            SlottedPage page = readPage(pageId);
            int slots = page.getSlotCount();
            for (int s = 0; s < slots; s++) {
                byte[] raw = page.read(s);
                if (raw != null) {
                    RecordCodec.decode(schema, raw);
                }
            }
        }
    }

    public synchronized void flush() {
        try {
            writeHeader();
            channel.force(true);
        } catch (IOException e) {
            throw new StorageException("Failed to flush table file: " + path, e);
        }
    }

    private void readHeader() {
        try {
            long fileSize = channel.size();
            if (fileSize < SlottedPage.PAGE_SIZE || fileSize % SlottedPage.PAGE_SIZE != 0) {
                throw new StorageCorruptionException("Corrupt table file size (" + fileSize + " bytes): " + path);
            }
            ByteBuffer buf = ByteBuffer.allocate(SlottedPage.PAGE_SIZE);
            readFully(buf, 0);
            buf.flip();
            pagesRead++;

            byte[] magic = new byte[4];
            buf.get(magic);
            for (int i = 0; i < MAGIC.length; i++) {
                if (magic[i] != MAGIC[i]) {
                    throw new StorageCorruptionException("Invalid magic bytes in table file: " + path);
                }
            }
            short version = buf.getShort();
            if (version != FORMAT_VERSION) {
                throw new StorageCorruptionException("Unsupported table file version " + version + " in " + path);
            }
            int filePageSize = buf.getInt();
            if (filePageSize != SlottedPage.PAGE_SIZE) {
                throw new StorageCorruptionException("Unsupported page size " + filePageSize + " in " + path);
            }
            this.pageCount = buf.getInt();
            this.nextRowId = buf.getLong();
            long storedCrc = Integer.toUnsignedLong(buf.getInt());

            CRC32 crc = new CRC32();
            crc.update(buf.array(), 0, HEADER_CRC_OFFSET);
            if (crc.getValue() != storedCrc) {
                throw new StorageCorruptionException("Header CRC32 mismatch in table file: " + path);
            }
            if (pageCount < 1) {
                throw new StorageCorruptionException("Corrupt pageCount (" + pageCount + ") in table file: " + path);
            }
            if (nextRowId < 1L) {
                throw new StorageCorruptionException("Corrupt nextRowId (" + nextRowId + ") in table file: " + path);
            }
            if ((long) pageCount * SlottedPage.PAGE_SIZE != fileSize) {
                throw new StorageCorruptionException("Header pageCount (" + pageCount
                        + ") does not match file size (" + fileSize + "): " + path);
            }
        } catch (IOException e) {
            throw new StorageException("Failed to read header of " + path, e);
        }
    }

    private void writeHeader() {
        try {
            byte[] header = new byte[SlottedPage.PAGE_SIZE];
            ByteBuffer buf = ByteBuffer.wrap(header);
            buf.put(MAGIC);
            buf.putShort(FORMAT_VERSION);
            buf.putInt(SlottedPage.PAGE_SIZE);
            buf.putInt(pageCount);
            buf.putLong(nextRowId);

            CRC32 crc = new CRC32();
            crc.update(header, 0, HEADER_CRC_OFFSET);
            buf.putInt((int) crc.getValue());

            buf.rewind();
            writeFully(buf, 0);
            pagesWritten++;
        } catch (IOException e) {
            throw new StorageException("Failed to write header of " + path, e);
        }
    }

    private SlottedPage readPage(int pageId) {
        try {
            long offset = (long) pageId * SlottedPage.PAGE_SIZE;
            ByteBuffer buf = ByteBuffer.allocate(SlottedPage.PAGE_SIZE);
            readFully(buf, offset);
            pagesRead++;
            return SlottedPage.fromBytes(buf.array(), pageId);
        } catch (IOException e) {
            throw new StorageException("Failed to read page " + pageId + " from " + path, e);
        }
    }

    private void writePage(SlottedPage page) {
        try {
            long offset = (long) page.getPageId() * SlottedPage.PAGE_SIZE;
            ByteBuffer buf = ByteBuffer.wrap(page.toBytesWithChecksum());
            writeFully(buf, offset);
            pagesWritten++;
        } catch (IOException e) {
            throw new StorageException("Failed to write page " + page.getPageId() + " to " + path, e);
        }
    }

    private void readFully(ByteBuffer buf, long position) throws IOException {
        long pos = position;
        while (buf.hasRemaining()) {
            int n = channel.read(buf, pos);
            if (n < 0) {
                throw new StorageCorruptionException("Unexpected EOF in table file " + path + " at offset " + pos);
            }
            pos += n;
        }
    }

    private void writeFully(ByteBuffer buf, long position) throws IOException {
        long pos = position;
        while (buf.hasRemaining()) {
            pos += channel.write(buf, pos);
        }
    }

    @Override
    public synchronized void close() {
        try {
            if (channel.isOpen()) {
                flush();
                channel.close();
            }
        } catch (IOException e) {
            throw new StorageException("Failed to close table file: " + path, e);
        }
    }
}
