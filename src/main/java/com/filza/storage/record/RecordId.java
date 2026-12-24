package com.filza.storage.record;

/**
 * Physical identifier pointing to a slot inside a slotted data page.
 */
public record RecordId(int pageId, int slotIndex) implements Comparable<RecordId> {
    @Override
    public int compareTo(RecordId other) {
        int cmp = Integer.compare(this.pageId, other.pageId);
        return cmp != 0 ? cmp : Integer.compare(this.slotIndex, other.slotIndex);
    }
}
