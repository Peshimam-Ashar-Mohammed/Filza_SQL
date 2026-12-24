# FilzaDB Binary Storage Format Specification

All FilzaDB binary files use **big-endian** byte order (`java.nio.ByteBuffer` default), UTF-8 strings, custom magic headers, format versions, and **CRC32** integrity checksums. Java object serialization (`ObjectOutputStream`) is **not** used anywhere.

## Directory Layout

```text
data/
├── catalog.fdb                           # Database/table/column/index/stats metadata
├── filza.wal                             # Append-only Write-Ahead Log
├── history.flog                          # Persistent change history for UNDO
└── <db_name>/
    ├── <table_name>.fdt                  # 4096-byte slotted-page table data
    └── <table_name>.<index_name>.fidx    # Persistent B+ tree index
```

## 1. Catalog File (`catalog.fdb`)

| Field | Size | Description |
|---|---|---|
| Magic | 4 bytes | `"FLZC"` |
| Version | 2 bytes | `1` (`short`) |
| Payload Length | 4 bytes | `int` byte length of payload |
| Payload | N bytes | Current DB, databases, tables, columns, defaults, indexes, stats |
| CRC32 | 4 bytes | CRC32 over Payload |

Written atomically via `catalog.fdb.tmp` + rename.

## 2. Table Data File (`*.fdt`)

Fixed **4096-byte** pages.

### Page 0 — File Header Page
| Offset | Size | Description |
|---|---|---|
| `0..3` | 4 bytes | Magic `"FLZT"` |
| `4..5` | 2 bytes | Format version `1` (`short`) |
| `6..9` | 4 bytes | Page size `4096` (`int`) |
| `10..13` | 4 bytes | Total page count including page 0 (`int`) |
| `14..21` | 8 bytes | Monotonic `nextRowId` (`long`) |
| `22..25` | 4 bytes | CRC32 over bytes `0..21` |
| `26..4095` | — | Reserved zero padding |

### Pages 1..N — Slotted Data Pages
| Offset | Size | Description |
|---|---|---|
| `0..3` | 4 bytes | `pageId` (`int`) |
| `4` | 1 byte | `pageType` (`1` = DATA) |
| `5` | 1 byte | `flags` |
| `6..7` | 2 bytes | `slotCount` (`uint16`) |
| `8..9` | 2 bytes | `freeStart` — end of forward-growing slot directory |
| `10..11` | 2 bytes | `freeEnd` — start of backward-growing payload region |
| `12..15` | 4 bytes | `nextPageId` (`int`) |
| `16..19` | 4 bytes | Reserved |
| `20..23` | 4 bytes | CRC32 over entire 4096-byte page (bytes `20..23` zeroed) |

Each slot entry (4 bytes, starting at byte 24) stores `(uint16 offset, uint16 length)`.
Deleted slots are tombstoned with `(0, 0)` and reused on subsequent inserts.
Updates overwrite in place when the new encoded record fits in the existing slot; otherwise the old slot is deleted and the record relocates while preserving its logical `rowId`.

### Record Payload Encoding (`RecordCodec`)
- `[8B]` `rowId` (`long`)
- `[ceil(columns / 8) B]` null bitmap (bit `i % 8` of byte `i / 8` set if column `i` is `NULL`)
- Non-null column values in schema order:
  - `INT`: 4-byte signed int
  - `BIGINT`: 8-byte signed long
  - `DECIMAL`: 8-byte IEEE-754 double
  - `BOOLEAN`: 1 byte (`0` or `1`)
  - `TEXT`: 4-byte UTF-8 byte length + UTF-8 bytes

## 3. B+ Tree Index File (`*.fidx`)

| Field | Size | Description |
|---|---|---|
| Magic | 4 bytes | `"FLZI"` |
| Version | 2 bytes | `1` (`short`) |
| Payload Length | 4 bytes | `int` |
| Payload | N bytes | `DataType` code, `unique` flag, `order`, sorted `(key, rowId)` entries |
| CRC32 | 4 bytes | CRC32 over Payload |

## 4. Write-Ahead Log (`filza.wal`)

File header: Magic `"FLZW"` (4B) + Version `1` (2B).
Each framed record: `[4B payloadLength][payload][4B CRC32]`.
Payload: `lsn`, `txId`, `opType` (`BEGIN`, `INSERT`, `UPDATE`, `DELETE`, `COMMIT`, `ROLLBACK`, `CHECKPOINT`), `dbName`, `tableName`, `rowId`, `beforeImage`, `afterImage`.
Corrupt records raise `StorageCorruptionException`; truncated tail frames from a mid-write crash stop scanning cleanly.

## 5. History Log (`history.flog`)

Header: Magic `"FLZH"` (4B) + Version `1` (2B) + Payload length (4B) + Payload + CRC32 (4B).
Stores `operationId`, timestamp, operation type, target database/table, statement summary, `undone` flag, and full row-level `WalRecord` before/after images.
