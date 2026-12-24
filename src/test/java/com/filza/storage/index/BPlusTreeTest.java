package com.filza.storage.index;

import com.filza.catalog.DataType;
import com.filza.storage.StorageCorruptionException;
import com.filza.storage.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BPlusTreeTest {

    @TempDir
    Path tempDir;

    @Test
    void insertsSplitsSearchesRangesDeletesAndPersists() {
        BPlusTree tree = new BPlusTree(DataType.INT, true, 4);
        for (int i = 100; i >= 1; i--) {
            tree.insert(i, i * 10L);
        }
        assertEquals(100, tree.size());
        assertTrue(tree.getHeight() >= 3, "Tree should split into multiple levels");
        assertEquals(List.of(420L), tree.find(42));
        assertEquals(List.of(), tree.find(999));

        List<Long> range = tree.range(10, true, 15, true);
        assertEquals(List.of(100L, 110L, 120L, 130L, 140L, 150L), range);

        assertThrows(StorageException.class, () -> tree.insert(50, 9999L));
        assertTrue(tree.delete(50, 500L));
        assertEquals(List.of(), tree.find(50));

        Path indexFile = tempDir.resolve("users.pk.fidx");
        tree.save(indexFile);

        BPlusTree loaded = BPlusTree.load(indexFile);
        assertEquals(99, loaded.size());
        assertEquals(List.of(420L), loaded.find(42));
        assertEquals(List.of(), loaded.find(50));
    }

    @Test
    void supportsNonUniqueKeysAndDetectsCorruption() throws Exception {
        BPlusTree tree = new BPlusTree(DataType.TEXT, false, 4);
        tree.insert("alice", 1L);
        tree.insert("alice", 2L);
        tree.insert("bob", 3L);
        assertEquals(List.of(1L, 2L), tree.find("alice"));

        Path file = tempDir.resolve("names.fidx");
        tree.save(file);
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length - 1] ^= 0x7F;
        Files.write(file, bytes);

        assertThrows(StorageCorruptionException.class, () -> BPlusTree.load(file));
    }
}
