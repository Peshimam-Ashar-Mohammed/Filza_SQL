package com.filza.storage.page;

import com.filza.storage.StorageCorruptionException;

import java.nio.ByteBuffer;
import java.util.zip.CRC32;

/**
 * A fixed-size 4096-byte slotted page storing variable-length records.
 * <p>
 * Layout:
 * <pre>
 *   Bytes [0..23]   Header (24 bytes):
 *     0..3   pageId (int)
 *     4      pageType (byte, 1 = DATA)
 *     5      flags (byte)
 *     6..7   slotCount (unsigned short)
 *     8..9   freeStart (unsigned short, end of slot directory)
 *     10..11 freeEnd (unsigned short, start of payload region)
 *     12..15 nextPageId (int, 0 if none)
 *     16..19 reserved (int)
 *     20..23 pageCRC32 (int, CRC32 over entire 4096-byte page with bytes 20..23 zeroed)
 *   Slot directory grows forward from byte 24 (4 bytes per slot: uint16 offset, uint16 length).
 *   Deleted slots are tombstoned with offset=0, length=0.
 *   Record payloads grow backward from byte 4096.
 * </pre>
 * </p>
 */
public class SlottedPage {

    public static final int PAGE_SIZE = 4096;
    public static final int HEADER_SIZE = 24;
    public static final int SLOT_SIZE = 4;
    public static final byte PAGE_TYPE_DATA = 1;
    private static final int CRC_OFFSET = 20;

    private final byte[] data;
    private final ByteBuffer buffer;

    public SlottedPage(int pageId) {
        this.data = new byte[PAGE_SIZE];
        this.buffer = ByteBuffer.wrap(this.data);
        buffer.putInt(0, pageId);
        buffer.put(4, PAGE_TYPE_DATA);
        buffer.put(5, (byte) 0);
        buffer.putShort(6, (short) 0);             // slotCount
        buffer.putShort(8, (short) HEADER_SIZE);   // freeStart
        buffer.putShort(10, (short) PAGE_SIZE);    // freeEnd
        buffer.putInt(12, 0);                      // nextPageId
        buffer.putInt(16, 0);                      // reserved
        updateChecksum();
    }

    private SlottedPage(byte[] rawBytes, int expectedPageId) {
        if (rawBytes.length != PAGE_SIZE) {
            throw new StorageCorruptionException("Invalid page size: " + rawBytes.length + " (expected " + PAGE_SIZE + ")");
        }
        this.data = rawBytes;
        this.buffer = ByteBuffer.wrap(this.data);
        verifyChecksum(expectedPageId);
    }

    public static SlottedPage fromBytes(byte[] rawBytes, int expectedPageId) {
        return new SlottedPage(rawBytes, expectedPageId);
    }

    public int getPageId() {
        return buffer.getInt(0);
    }

    public int getSlotCount() {
        return Short.toUnsignedInt(buffer.getShort(6));
    }

    public int getFreeStart() {
        return Short.toUnsignedInt(buffer.getShort(8));
    }

    public int getFreeEnd() {
        return Short.toUnsignedInt(buffer.getShort(10));
    }

    public int getFreeSpace() {
        return getFreeEnd() - getFreeStart();
    }

    public int getNextPageId() {
        return buffer.getInt(12);
    }

    public void setNextPageId(int nextPageId) {
        buffer.putInt(12, nextPageId);
    }

    public boolean canFit(int payloadLength) {
        // Need room for a new slot entry plus payload bytes
        return getFreeSpace() >= SLOT_SIZE + payloadLength;
    }

    /**
     * Inserts a record payload and returns the assigned slot index, or {@code -1} if insufficient space.
     */
    public int insert(byte[] payload) {
        if (payload.length > PAGE_SIZE - HEADER_SIZE - SLOT_SIZE) {
            throw new IllegalArgumentException("Record size " + payload.length + " exceeds maximum slotted page capacity");
        }
        // Try reusing a deleted slot first if only payload space is needed
        int reusableSlot = findDeletedSlot();
        int needed = (reusableSlot >= 0 ? 0 : SLOT_SIZE) + payload.length;
        if (getFreeSpace() < needed) {
            return -1;
        }

        int newFreeEnd = getFreeEnd() - payload.length;
        System.arraycopy(payload, 0, data, newFreeEnd, payload.length);
        buffer.putShort(10, (short) newFreeEnd);

        int slotIndex;
        if (reusableSlot >= 0) {
            slotIndex = reusableSlot;
        } else {
            slotIndex = getSlotCount();
            buffer.putShort(6, (short) (slotIndex + 1));
            buffer.putShort(8, (short) (getFreeStart() + SLOT_SIZE));
        }
        writeSlot(slotIndex, newFreeEnd, payload.length);
        return slotIndex;
    }

    public byte[] read(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= getSlotCount()) {
            return null;
        }
        int offset = getSlotOffset(slotIndex);
        int length = getSlotLength(slotIndex);
        if (offset == 0 && length == 0) {
            return null; // deleted slot
        }
        if (offset < HEADER_SIZE || offset + length > PAGE_SIZE) {
            throw new StorageCorruptionException("Corrupt slot pointer in page " + getPageId() + " slot " + slotIndex);
        }
        byte[] result = new byte[length];
        System.arraycopy(data, offset, result, 0, length);
        return result;
    }

    /**
     * Updates a record in place if the new payload fits inside the existing slot.
     * Returns {@code true} if updated in place, {@code false} if the caller should relocate it.
     */
    public boolean updateInPlace(int slotIndex, byte[] newPayload) {
        if (slotIndex < 0 || slotIndex >= getSlotCount()) {
            return false;
        }
        int offset = getSlotOffset(slotIndex);
        int oldLength = getSlotLength(slotIndex);
        if (offset == 0 && oldLength == 0) {
            return false;
        }
        if (newPayload.length <= oldLength) {
            System.arraycopy(newPayload, 0, data, offset, newPayload.length);
            writeSlot(slotIndex, offset, newPayload.length);
            return true;
        }
        return false;
    }

    public boolean delete(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= getSlotCount()) {
            return false;
        }
        int offset = getSlotOffset(slotIndex);
        int length = getSlotLength(slotIndex);
        if (offset == 0 && length == 0) {
            return false;
        }
        writeSlot(slotIndex, 0, 0);
        return true;
    }

    public byte[] toBytesWithChecksum() {
        updateChecksum();
        return data;
    }

    private int findDeletedSlot() {
        int count = getSlotCount();
        for (int i = 0; i < count; i++) {
            if (getSlotOffset(i) == 0 && getSlotLength(i) == 0) {
                return i;
            }
        }
        return -1;
    }

    private int getSlotOffset(int slotIndex) {
        return Short.toUnsignedInt(buffer.getShort(HEADER_SIZE + slotIndex * SLOT_SIZE));
    }

    private int getSlotLength(int slotIndex) {
        return Short.toUnsignedInt(buffer.getShort(HEADER_SIZE + slotIndex * SLOT_SIZE + 2));
    }

    private void writeSlot(int slotIndex, int offset, int length) {
        int pos = HEADER_SIZE + slotIndex * SLOT_SIZE;
        buffer.putShort(pos, (short) offset);
        buffer.putShort(pos + 2, (short) length);
    }

    private void updateChecksum() {
        buffer.putInt(CRC_OFFSET, 0);
        CRC32 crc = new CRC32();
        crc.update(data, 0, PAGE_SIZE);
        buffer.putInt(CRC_OFFSET, (int) crc.getValue());
    }

    private void verifyChecksum(int expectedPageId) {
        int storedPageId = buffer.getInt(0);
        if (storedPageId != expectedPageId) {
            throw new StorageCorruptionException("Page ID mismatch: expected " + expectedPageId + ", found " + storedPageId);
        }
        if (buffer.get(4) != PAGE_TYPE_DATA) {
            throw new StorageCorruptionException("Unexpected page type in page " + expectedPageId + ": " + buffer.get(4));
        }
        long storedCrc = Integer.toUnsignedLong(buffer.getInt(CRC_OFFSET));
        buffer.putInt(CRC_OFFSET, 0);
        CRC32 crc = new CRC32();
        crc.update(data, 0, PAGE_SIZE);
        buffer.putInt(CRC_OFFSET, (int) storedCrc);
        if (crc.getValue() != storedCrc) {
            throw new StorageCorruptionException("CRC32 checksum mismatch in data page " + expectedPageId);
        }
        verifyStructuralInvariants(expectedPageId);
    }

    private void verifyStructuralInvariants(int pageId) {
        int slotCount = getSlotCount();
        int freeStart = getFreeStart();
        int freeEnd = getFreeEnd();
        int expectedFreeStart = HEADER_SIZE + slotCount * SLOT_SIZE;
        if (freeStart != expectedFreeStart) {
            throw new StorageCorruptionException("Corrupt freeStart in page " + pageId
                    + ": expected " + expectedFreeStart + ", found " + freeStart);
        }
        if (freeStart > freeEnd || freeEnd > PAGE_SIZE) {
            throw new StorageCorruptionException("Corrupt free-space bounds in page " + pageId
                    + ": freeStart=" + freeStart + ", freeEnd=" + freeEnd);
        }
        for (int i = 0; i < slotCount; i++) {
            int offset = getSlotOffset(i);
            int length = getSlotLength(i);
            if (offset == 0 && length == 0) {
                continue; // tombstoned deleted slot
            }
            if (offset < freeEnd || length <= 0 || offset + length > PAGE_SIZE) {
                throw new StorageCorruptionException("Corrupt slot bounds in page " + pageId
                        + " slot " + i + ": offset=" + offset + ", length=" + length + ", freeEnd=" + freeEnd);
            }
        }
    }
}
