package com.filza.storage.index;

import com.filza.catalog.DataType;
import com.filza.storage.StorageCorruptionException;
import com.filza.storage.StorageException;
import com.filza.storage.StorageLimits;
import com.filza.storage.codec.BinaryIo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * A genuine B+ tree index mapping typed column keys to table {@code rowId}s.
 * <p>
 * Leaf nodes are linked via {@code nextLeaf} for fast ordered range scans.
 * Persists to disk in a custom binary format ({@code .fidx}) with magic bytes
 * {@code "FLZI"}, format version, and a CRC32 checksum.
 * </p>
 */
public class BPlusTree {

    private static final byte[] MAGIC = {'F', 'L', 'Z', 'I'};
    private static final short FORMAT_VERSION = 1;
    public static final int DEFAULT_ORDER = 32;

    private final DataType keyType;
    private final boolean unique;
    private final int order;
    private Node root;
    private int entryCount;
    private long nodesVisited;

    public BPlusTree(DataType keyType, boolean unique) {
        this(keyType, unique, DEFAULT_ORDER);
    }

    public BPlusTree(DataType keyType, boolean unique, int order) {
        if (order < 3) {
            throw new IllegalArgumentException("B+ tree order must be >= 3");
        }
        this.keyType = keyType;
        this.unique = unique;
        this.order = order;
        this.root = new LeafNode();
    }

    public DataType getKeyType() {
        return keyType;
    }

    public boolean isUnique() {
        return unique;
    }

    public int getOrder() {
        return order;
    }

    public int size() {
        return entryCount;
    }

    public long getNodesVisited() {
        return nodesVisited;
    }

    public void resetStats() {
        nodesVisited = 0;
    }

    public void clear() {
        root = new LeafNode();
        entryCount = 0;
    }

    public boolean containsKey(Object key) {
        return key != null && !find(key).isEmpty();
    }

    public List<Long> find(Object key) {
        if (key == null) {
            return List.of();
        }
        LeafNode leaf = findLeaf(key);
        int idx = leaf.findKeyIndex(key);
        if (idx >= 0) {
            return List.copyOf(leaf.values.get(idx));
        }
        return List.of();
    }

    public List<Long> range(Object low, boolean lowInclusive, Object high, boolean highInclusive) {
        List<Long> results = new ArrayList<>();
        LeafNode leaf = (low != null) ? findLeaf(low) : leftmostLeaf();

        while (leaf != null) {
            nodesVisited++;
            for (int i = 0; i < leaf.keys.size(); i++) {
                Object k = leaf.keys.get(i);
                if (low != null) {
                    int cmpLow = compareKeys(k, low);
                    if (cmpLow < 0 || (cmpLow == 0 && !lowInclusive)) {
                        continue;
                    }
                }
                if (high != null) {
                    int cmpHigh = compareKeys(k, high);
                    if (cmpHigh > 0 || (cmpHigh == 0 && !highInclusive)) {
                        return results;
                    }
                }
                results.addAll(leaf.values.get(i));
            }
            leaf = leaf.next;
        }
        return results;
    }

    public void insert(Object key, long rowId) {
        if (key == null) {
            // NULL keys are excluded from uniqueness/lookup checks (SQL semantics)
            return;
        }
        SplitResult split = insertInternal(root, key, rowId);
        if (split != null) {
            InternalNode newRoot = new InternalNode();
            newRoot.keys.add(split.promotedKey);
            newRoot.children.add(root);
            newRoot.children.add(split.rightNode);
            root = newRoot;
        }
    }

    public boolean delete(Object key, long rowId) {
        if (key == null) {
            return false;
        }
        LeafNode leaf = findLeaf(key);
        int idx = leaf.findKeyIndex(key);
        if (idx < 0) {
            return false;
        }
        List<Long> rowIds = leaf.values.get(idx);
        boolean removed = rowIds.remove(rowId);
        if (removed) {
            entryCount--;
            if (rowIds.isEmpty()) {
                leaf.keys.remove(idx);
                leaf.values.remove(idx);
            }
        }
        return removed;
    }

    public List<Entry> allEntries() {
        List<Entry> out = new ArrayList<>(entryCount);
        LeafNode leaf = leftmostLeaf();
        while (leaf != null) {
            for (int i = 0; i < leaf.keys.size(); i++) {
                Object key = leaf.keys.get(i);
                for (Long rowId : leaf.values.get(i)) {
                    out.add(new Entry(key, rowId));
                }
            }
            leaf = leaf.next;
        }
        return out;
    }

    public int getHeight() {
        int h = 1;
        Node curr = root;
        while (curr instanceof InternalNode internal) {
            h++;
            curr = internal.children.get(0);
        }
        return h;
    }

    /**
     * Verifies all B+ tree structural invariants: balanced leaf depth, sorted keys,
     * acyclic leaf linked list, accurate entry count, and uniqueness constraints.
     *
     * @throws StorageCorruptionException if any invariant is violated
     */
    public void validateInvariants() {
        int[] leafDepth = {-1};
        long[] counted = {0L};
        List<LeafNode> treeLeaves = new ArrayList<>();
        validateNode(root, 0, leafDepth, counted, treeLeaves, null, null);

        if (counted[0] != entryCount) {
            throw new StorageCorruptionException("B+ tree entryCount mismatch: expected " + entryCount + ", counted " + counted[0]);
        }

        // Verify leaf linked-list matches left-to-right tree traversal with no cycles
        Set<LeafNode> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        LeafNode curr = leftmostLeaf();
        int chainIndex = 0;
        while (curr != null) {
            if (!visited.add(curr)) {
                throw new StorageCorruptionException("Cycle detected in B+ tree leaf linked list");
            }
            if (chainIndex >= treeLeaves.size() || treeLeaves.get(chainIndex) != curr) {
                throw new StorageCorruptionException("B+ tree leaf linked list out of sync with internal nodes at leaf " + chainIndex);
            }
            chainIndex++;
            curr = curr.next;
        }
        if (chainIndex != treeLeaves.size()) {
            throw new StorageCorruptionException("B+ tree leaf linked list length mismatch: " + chainIndex + " vs " + treeLeaves.size());
        }
    }

    private void validateNode(
            Node node,
            int depth,
            int[] leafDepth,
            long[] counted,
            List<LeafNode> treeLeaves,
            Object lowerBound,
            Object upperBound
    ) {
        if (node instanceof LeafNode leaf) {
            if (leafDepth[0] == -1) {
                leafDepth[0] = depth;
            } else if (leafDepth[0] != depth) {
                throw new StorageCorruptionException("Unbalanced B+ tree leaf depth: " + depth + " vs " + leafDepth[0]);
            }
            if (leaf.keys.size() != leaf.values.size()) {
                throw new StorageCorruptionException("B+ tree leaf keys/values size mismatch");
            }
            Object prevKey = null;
            for (int i = 0; i < leaf.keys.size(); i++) {
                Object key = leaf.keys.get(i);
                if (prevKey != null && compareKeys(prevKey, key) >= 0) {
                    throw new StorageCorruptionException("B+ tree leaf keys not strictly sorted: " + prevKey + " >= " + key);
                }
                if (lowerBound != null && compareKeys(key, lowerBound) < 0) {
                    throw new StorageCorruptionException("B+ tree key " + key + " violates lower routing bound " + lowerBound);
                }
                if (upperBound != null && compareKeys(key, upperBound) >= 0) {
                    throw new StorageCorruptionException("B+ tree key " + key + " violates upper routing bound " + upperBound);
                }
                List<Long> rowIds = leaf.values.get(i);
                if (rowIds.isEmpty()) {
                    throw new StorageCorruptionException("B+ tree leaf key " + key + " has empty rowId list");
                }
                if (unique && rowIds.size() > 1) {
                    throw new StorageCorruptionException("Unique B+ tree key " + key + " has duplicate rowIds: " + rowIds);
                }
                counted[0] += rowIds.size();
                prevKey = key;
            }
            treeLeaves.add(leaf);
            return;
        }
        InternalNode internal = (InternalNode) node;
        if (internal.children.size() != internal.keys.size() + 1) {
            throw new StorageCorruptionException("B+ tree internal node children/keys mismatch");
        }
        for (int i = 0; i < internal.children.size(); i++) {
            Object childLower = (i == 0) ? lowerBound : internal.keys.get(i - 1);
            Object childUpper = (i == internal.keys.size()) ? upperBound : internal.keys.get(i);
            validateNode(internal.children.get(i), depth + 1, leafDepth, counted, treeLeaves, childLower, childUpper);
        }
    }

    public void save(Path file) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(baos)) {
                out.writeByte(keyType.getCode());
                out.writeBoolean(unique);
                out.writeInt(order);
                List<Entry> entries = allEntries();
                out.writeInt(entries.size());
                for (Entry entry : entries) {
                    writeKey(out, entry.key());
                    out.writeLong(entry.rowId());
                }
            }
            byte[] payload = baos.toByteArray();
            CRC32 crc = new CRC32();
            crc.update(payload);

            ByteBuffer buf = ByteBuffer.allocate(MAGIC.length + 2 + 4 + payload.length + 4);
            buf.put(MAGIC);
            buf.putShort(FORMAT_VERSION);
            buf.putInt(payload.length);
            buf.put(payload);
            buf.putInt((int) crc.getValue());

            BinaryIo.writeAtomic(file, buf.array());
        } catch (IOException e) {
            throw new StorageException("Failed to save B+ tree index to " + file, e);
        }
    }

    public static BPlusTree load(Path file) {
        return load(file, StorageLimits.defaults());
    }

    public static BPlusTree load(Path file, StorageLimits limits) {
        byte[] allBytes = BinaryIo.readFileBounded(file, limits.maxPayloadBytes() + 64L, "index file");
        if (allBytes.length < MAGIC.length + 2 + 4 + 4) {
            throw new StorageCorruptionException("Truncated index file: " + file);
        }
        ByteBuffer buf = ByteBuffer.wrap(allBytes);
        byte[] magic = new byte[4];
        buf.get(magic);
        for (int i = 0; i < MAGIC.length; i++) {
            if (magic[i] != MAGIC[i]) {
                throw new StorageCorruptionException("Invalid magic bytes in index file: " + file);
            }
        }
        short version = buf.getShort();
        if (version != FORMAT_VERSION) {
            throw new StorageCorruptionException("Unsupported index format version: " + version);
        }
        int payloadLen = buf.getInt();
        if (payloadLen < 0 || payloadLen > limits.maxPayloadBytes() || buf.remaining() != payloadLen + 4) {
            throw new StorageCorruptionException("Corrupt index file length: " + file);
        }
        byte[] payload = new byte[payloadLen];
        buf.get(payload);
        long storedCrc = Integer.toUnsignedLong(buf.getInt());

        CRC32 crc = new CRC32();
        crc.update(payload);
        if (crc.getValue() != storedCrc) {
            throw new StorageCorruptionException("CRC32 checksum mismatch in index file: " + file);
        }

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            DataType type = DataType.fromCode(in.readByte());
            boolean unique = in.readBoolean();
            int order = in.readInt();
            if (order < 3 || order > limits.maxIndexOrder()) {
                throw new StorageCorruptionException("Corrupt B+ tree order " + order + " in index file: " + file);
            }
            int count = BinaryIo.readBoundedCount(in, limits.maxIndexEntries(), "index entry");
            BPlusTree tree = new BPlusTree(type, unique, order);
            for (int i = 0; i < count; i++) {
                Object key = readKey(in, type, limits);
                long rowId = in.readLong();
                try {
                    tree.insert(key, rowId);
                } catch (StorageException e) {
                    throw new StorageCorruptionException("Corrupt duplicate key in unique index file: " + file);
                }
            }
            BinaryIo.verifyNoTrailingBytes(in, "index payload");
            return tree;
        } catch (IOException | com.filza.catalog.CatalogException e) {
            throw new StorageCorruptionException("Corrupt payload in index file: " + file);
        }
    }

    private void writeKey(DataOutputStream out, Object key) throws IOException {
        switch (keyType) {
            case INT -> out.writeInt(((Number) key).intValue());
            case BIGINT -> out.writeLong(((Number) key).longValue());
            case DECIMAL -> out.writeDouble(((Number) key).doubleValue());
            case BOOLEAN -> out.writeBoolean((Boolean) key);
            case TEXT -> {
                byte[] utf8 = key.toString().getBytes(StandardCharsets.UTF_8);
                out.writeInt(utf8.length);
                out.write(utf8);
            }
        }
    }

    private static Object readKey(DataInputStream in, DataType type, StorageLimits limits) throws IOException {
        return switch (type) {
            case INT -> in.readInt();
            case BIGINT -> in.readLong();
            case DECIMAL -> in.readDouble();
            case BOOLEAN -> in.readBoolean();
            case TEXT -> BinaryIo.readBoundedString(in, limits.maxStringBytes(), "index TEXT key");
        };
    }

    private SplitResult insertInternal(Node node, Object key, long rowId) {
        if (node instanceof LeafNode leaf) {
            int pos = leaf.insertionPoint(key);
            if (pos < leaf.keys.size() && compareKeys(leaf.keys.get(pos), key) == 0) {
                if (unique && !leaf.values.get(pos).isEmpty()) {
                    throw new StorageException("Unique index violation for key: " + key);
                }
                leaf.values.get(pos).add(rowId);
                entryCount++;
                return null;
            }
            leaf.keys.add(pos, key);
            List<Long> ids = new ArrayList<>();
            ids.add(rowId);
            leaf.values.add(pos, ids);
            entryCount++;

            if (leaf.keys.size() >= order) {
                int mid = leaf.keys.size() / 2;
                LeafNode right = new LeafNode();
                right.keys.addAll(leaf.keys.subList(mid, leaf.keys.size()));
                right.values.addAll(leaf.values.subList(mid, leaf.values.size()));
                leaf.keys.subList(mid, leaf.keys.size()).clear();
                leaf.values.subList(mid, leaf.values.size()).clear();
                right.next = leaf.next;
                leaf.next = right;
                return new SplitResult(right.keys.get(0), right);
            }
            return null;
        }

        InternalNode internal = (InternalNode) node;
        int childIdx = internal.findChildIndex(key);
        SplitResult split = insertInternal(internal.children.get(childIdx), key, rowId);
        if (split == null) {
            return null;
        }
        internal.keys.add(childIdx, split.promotedKey);
        internal.children.add(childIdx + 1, split.rightNode);

        if (internal.keys.size() >= order) {
            int mid = internal.keys.size() / 2;
            Object promoted = internal.keys.get(mid);
            InternalNode right = new InternalNode();
            right.keys.addAll(internal.keys.subList(mid + 1, internal.keys.size()));
            right.children.addAll(internal.children.subList(mid + 1, internal.children.size()));
            internal.keys.subList(mid, internal.keys.size()).clear();
            internal.children.subList(mid + 1, internal.children.size()).clear();
            return new SplitResult(promoted, right);
        }
        return null;
    }

    private LeafNode findLeaf(Object key) {
        Node curr = root;
        while (curr instanceof InternalNode internal) {
            nodesVisited++;
            curr = internal.children.get(internal.findChildIndex(key));
        }
        nodesVisited++;
        return (LeafNode) curr;
    }

    private LeafNode leftmostLeaf() {
        Node curr = root;
        while (curr instanceof InternalNode internal) {
            nodesVisited++;
            curr = internal.children.get(0);
        }
        return (LeafNode) curr;
    }

    private int compareKeys(Object a, Object b) {
        return DataType.compareValues(a, b);
    }

    public record Entry(Object key, long rowId) {
    }

    private record SplitResult(Object promotedKey, Node rightNode) {
    }

    private abstract static class Node {
        final List<Object> keys = new ArrayList<>();
    }

    private final class InternalNode extends Node {
        final List<Node> children = new ArrayList<>();

        int findChildIndex(Object key) {
            int lo = 0;
            int hi = keys.size();
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (compareKeys(key, keys.get(mid)) >= 0) {
                    lo = mid + 1;
                } else {
                    hi = mid;
                }
            }
            return lo;
        }
    }

    private final class LeafNode extends Node {
        final List<List<Long>> values = new ArrayList<>();
        LeafNode next;

        int findKeyIndex(Object key) {
            int idx = insertionPoint(key);
            if (idx < keys.size() && compareKeys(keys.get(idx), key) == 0) {
                return idx;
            }
            return -1;
        }

        int insertionPoint(Object key) {
            int lo = 0;
            int hi = keys.size();
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (compareKeys(keys.get(mid), key) < 0) {
                    lo = mid + 1;
                } else {
                    hi = mid;
                }
            }
            return lo;
        }
    }
}
