package com.filza.storage;

import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.DataType;
import com.filza.catalog.TableMetadata;
import com.filza.storage.codec.RecordCodec;
import com.filza.storage.page.SlottedPage;
import com.filza.storage.page.TableFile;
import com.filza.storage.record.RecordId;
import com.filza.storage.record.StoredRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageEngineTest {

    @TempDir
    Path tempDir;

    private TableMetadata sampleSchema() {
        return new TableMetadata("users", List.of(
                new ColumnMetadata("id", DataType.INT, true, true, false, false, null),
                new ColumnMetadata("big", DataType.BIGINT, false, false, true, false, null),
                new ColumnMetadata("score", DataType.DECIMAL, false, false, true, false, null),
                new ColumnMetadata("name", DataType.TEXT, false, false, true, false, null),
                new ColumnMetadata("active", DataType.BOOLEAN, false, false, true, false, null)
        ));
    }

    @Test
    void recordCodecRoundTripsAllTypesNullsAndUnicode() {
        TableMetadata schema = sampleSchema();
        Object[] row = {1, 9_999_999_999L, 98.75, "Ashar 💜 Filza", true};
        byte[] encoded = RecordCodec.encode(schema, 42L, row);
        RecordCodec.DecodedRecord decoded = RecordCodec.decode(schema, encoded);

        assertEquals(42L, decoded.rowId());
        assertArrayEquals(row, decoded.values());

        Object[] withNulls = {2, null, null, null, false};
        RecordCodec.DecodedRecord decodedNulls = RecordCodec.decode(schema, RecordCodec.encode(schema, 43L, withNulls));
        assertEquals(43L, decodedNulls.rowId());
        assertNull(decodedNulls.values()[1]);
        assertNull(decodedNulls.values()[2]);
        assertNull(decodedNulls.values()[3]);
        assertEquals(false, decodedNulls.values()[4]);
    }

    @Test
    void slottedPageHandlesInsertUpdateDeleteAndCorruption() {
        SlottedPage page = new SlottedPage(1);
        int s0 = page.insert("hello".getBytes());
        int s1 = page.insert("world!".getBytes());
        assertEquals(0, s0);
        assertEquals(1, s1);
        assertArrayEquals("hello".getBytes(), page.read(s0));
        assertTrue(page.updateInPlace(s0, "hi".getBytes()));
        assertArrayEquals("hi".getBytes(), page.read(s0));
        assertTrue(page.delete(s0));
        assertNull(page.read(s0));

        // Reuse deleted slot
        int reused = page.insert("reused".getBytes());
        assertEquals(s0, reused);
        assertArrayEquals("reused".getBytes(), page.read(reused));

        byte[] raw = page.toBytesWithChecksum().clone();
        SlottedPage verified = SlottedPage.fromBytes(raw.clone(), 1);
        assertArrayEquals("world!".getBytes(), verified.read(s1));

        // Corrupt a data byte
        raw[SlottedPage.PAGE_SIZE - 5] ^= 0xFF;
        assertThrows(StorageCorruptionException.class, () -> SlottedPage.fromBytes(raw, 1));
    }

    @Test
    void tableFilePersistsAcrossRestartSupportsMultiPageAndRelocation() {
        TableMetadata schema = sampleSchema();
        Path file = tempDir.resolve("users.fdt");

        RecordId firstRid;
        try (TableFile tf = new TableFile(file, schema)) {
            StoredRecord first = tf.insert(new Object[]{1, 100L, 1.5, "short", true});
            firstRid = first.getRecordId();
            for (int i = 2; i <= 250; i++) {
                tf.insert(new Object[]{i, i * 10L, i * 0.5, "user_" + i + "_" + "x".repeat(40), i % 2 == 0});
            }
            // Grow record 1 so it must relocate out of its original slot
            RecordId relocated = tf.update(firstRid, first.getRowId(),
                    new Object[]{1, 100L, 1.5, "much_longer_value_" + "y".repeat(80), true});
            assertNotEquals(firstRid, relocated);
            assertTrue(tf.getPageCount() > 2, "Expected multiple pages to be allocated");
            assertTrue(tf.deleteByRowId(50L));
        }

        try (TableFile reopened = new TableFile(file, schema)) {
            reopened.verifyIntegrity();
            List<StoredRecord> all = reopened.scanAll();
            assertEquals(249, all.size());
            assertTrue(reopened.findByRowId(1L).isPresent());
            assertTrue(reopened.findByRowId(1L).get().getValue(3).toString().startsWith("much_longer_value_"));
            assertTrue(reopened.findByRowId(50L).isEmpty());
        }
    }

    @Test
    void tableFileDetectsCorruptionAndTruncation() throws Exception {
        TableMetadata schema = sampleSchema();
        Path file = tempDir.resolve("corrupt.fdt");
        try (TableFile tf = new TableFile(file, schema)) {
            tf.insert(new Object[]{1, 1L, 1.0, "test", true});
        }

        byte[] bytes = Files.readAllBytes(file);
        bytes[SlottedPage.PAGE_SIZE + 100] ^= 0x33; // corrupt data page 1
        Files.write(file, bytes);

        try (TableFile reopened = new TableFile(file, schema)) {
            assertThrows(StorageCorruptionException.class, reopened::verifyIntegrity);
        }

        Files.write(file, new byte[]{1, 2, 3, 4});
        assertThrows(StorageCorruptionException.class, () -> new TableFile(file, schema));
    }
}
