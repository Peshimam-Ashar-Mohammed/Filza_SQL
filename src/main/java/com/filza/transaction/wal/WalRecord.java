package com.filza.transaction.wal;

import java.util.Objects;

/**
 * A single entry in the FilzaDB Write-Ahead Log (WAL).
 */
public record WalRecord(
        long lsn,
        long txId,
        OpType opType,
        String dbName,
        String tableName,
        long rowId,
        byte[] beforeImage,
        byte[] afterImage
) {
    public enum OpType {
        BEGIN((byte) 1),
        INSERT((byte) 2),
        UPDATE((byte) 3),
        DELETE((byte) 4),
        COMMIT((byte) 5),
        ROLLBACK((byte) 6),
        CHECKPOINT((byte) 7);

        private final byte code;

        OpType(byte code) {
            this.code = code;
        }

        public byte getCode() {
            return code;
        }

        public static OpType fromCode(byte code) {
            for (OpType t : values()) {
                if (t.code == code) {
                    return t;
                }
            }
            throw new IllegalArgumentException("Unknown WAL opType code: " + code);
        }
    }

    public WalRecord {
        Objects.requireNonNull(opType, "opType must not be null");
        dbName = dbName == null ? "" : dbName;
        tableName = tableName == null ? "" : tableName;
        beforeImage = beforeImage == null ? new byte[0] : beforeImage.clone();
        afterImage = afterImage == null ? new byte[0] : afterImage.clone();
    }
}
