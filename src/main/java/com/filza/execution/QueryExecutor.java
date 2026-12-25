package com.filza.execution;

import com.filza.catalog.Catalog;
import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.DataType;
import com.filza.catalog.DatabaseMetadata;
import com.filza.catalog.IndexMetadata;
import com.filza.catalog.TableMetadata;
import com.filza.execution.operators.ExpressionEvaluator;
import com.filza.execution.operators.RowContext;
import com.filza.execution.operators.SelectOperator;
import com.filza.history.HistoryEntry;
import com.filza.history.HistoryManager;
import com.filza.optimizer.QueryOptimizer;
import com.filza.planner.QueryPlan;
import com.filza.semantic.SemanticAnalyzer;
import com.filza.sql.ast.Expression;
import com.filza.sql.ast.Statement;
import com.filza.storage.IntegrityChecker;
import com.filza.storage.StorageLimits;
import com.filza.storage.StorageManager;
import com.filza.storage.codec.RecordCodec;
import com.filza.storage.index.BPlusTree;
import com.filza.storage.index.IndexManager;
import com.filza.storage.page.TableFile;
import com.filza.storage.record.StoredRecord;
import com.filza.transaction.Transaction;
import com.filza.transaction.TransactionManager;
import com.filza.transaction.wal.WalRecord;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Executes validated FSQL AST statements against the persistent catalog,
 * page-based storage engine, B+ tree indexes, WAL transaction manager, and history log.
 */
public class QueryExecutor {

    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final Catalog catalog;
    private final StorageManager storageManager;
    private final IndexManager indexManager;
    private final TransactionManager transactionManager;
    private final HistoryManager historyManager;
    private final StorageLimits limits;
    private final SemanticAnalyzer semanticAnalyzer;
    private final QueryOptimizer optimizer;

    public QueryExecutor(
            Catalog catalog,
            StorageManager storageManager,
            IndexManager indexManager,
            TransactionManager transactionManager,
            HistoryManager historyManager
    ) {
        this(catalog, storageManager, indexManager, transactionManager, historyManager, StorageLimits.defaults());
    }

    public QueryExecutor(
            Catalog catalog,
            StorageManager storageManager,
            IndexManager indexManager,
            TransactionManager transactionManager,
            HistoryManager historyManager,
            StorageLimits limits
    ) {
        this.catalog = catalog;
        this.storageManager = storageManager;
        this.indexManager = indexManager;
        this.transactionManager = transactionManager;
        this.historyManager = historyManager;
        this.limits = limits;
        this.semanticAnalyzer = new SemanticAnalyzer(catalog);
        this.optimizer = new QueryOptimizer();
    }

    public QueryResult execute(Statement statement, String rawSql) {
        long startNanos = System.nanoTime();
        semanticAnalyzer.validate(statement);

        return switch (statement) {
            case Statement.CreateDatabase cd -> executeCreateDatabase(cd, startNanos);
            case Statement.DropDatabase dd -> executeDropDatabase(dd, startNanos);
            case Statement.UseDatabase ud -> executeUseDatabase(ud, startNanos);
            case Statement.CloseDatabase ignored -> executeCloseDatabase(startNanos);
            case Statement.ShowDatabases ignored -> executeShowDatabases(startNanos);
            case Statement.ShowTables ignored -> executeShowTables(startNanos);
            case Statement.ShowTableStatus ignored -> executeShowTableStatus(startNanos);
            case Statement.ShowIndexes si -> executeShowIndexes(si, startNanos);
            case Statement.DescribeTable dt -> executeDescribe(dt, startNanos);
            case Statement.CountRows cr -> executeCountRows(cr, startNanos);
            case Statement.CreateTable ct -> executeCreateTable(ct, startNanos);
            case Statement.DropTable dt -> executeDropTable(dt, startNanos);
            case Statement.CreateIndex ci -> executeCreateIndex(ci, startNanos);
            case Statement.DropIndex di -> executeDropIndex(di, startNanos);
            case Statement.Insert ins -> executeInsert(ins, rawSql, startNanos);
            case Statement.Select sel -> executeSelect(sel, startNanos);
            case Statement.Update upd -> executeUpdate(upd, rawSql, startNanos);
            case Statement.Delete del -> executeDelete(del, rawSql, startNanos);
            case Statement.BeginTransaction ignored -> executeBegin(startNanos);
            case Statement.Commit ignored -> executeCommit(startNanos);
            case Statement.Rollback ignored -> executeRollback(startNanos);
            case Statement.Preview p -> executePreview(p, startNanos);
            case Statement.ShowHistory ignored -> executeShowHistory(startNanos);
            case Statement.Undo u -> executeUndo(u, startNanos);
            case Statement.Explain e -> executeExplain(e, startNanos);
            case Statement.Profile p -> executeProfile(p, rawSql, startNanos);
            case Statement.AnalyzeTable at -> executeAnalyze(at, startNanos);
            case Statement.CheckDatabase ignored -> executeCheckDatabase(startNanos);
            case Statement.ReindexTable rt -> executeReindex(rt, startNanos);
        };
    }

    // ---- Database & Schema DDL ----

    private QueryResult executeCreateDatabase(Statement.CreateDatabase cd, long start) {
        catalog.createDatabase(cd.name());
        storageManager.createDatabaseDirectory(cd.name());
        return QueryResult.messageOnly("Database '" + cd.name() + "' created.", elapsed(start));
    }

    private QueryResult executeDropDatabase(Statement.DropDatabase dd, long start) {
        DatabaseMetadata db = catalog.requireDatabase(dd.name());
        indexManager.clearCacheForDatabase(db.getName());
        storageManager.dropDatabaseDirectory(db.getName());
        catalog.dropDatabase(db.getName());
        return QueryResult.messageOnly("Database '" + db.getName() + "' dropped.", elapsed(start));
    }

    private QueryResult executeUseDatabase(Statement.UseDatabase ud, long start) {
        catalog.useDatabase(ud.name());
        return QueryResult.messageOnly("Opened database '" + catalog.getCurrentDatabaseName() + "'.", elapsed(start));
    }

    private QueryResult executeCloseDatabase(long start) {
        if (transactionManager.hasActiveTransaction()) {
            throw new ExecutionException("Cannot close database while a transaction is active. COMMIT or ROLLBACK first.");
        }
        String closed = catalog.closeDatabase();
        if (closed == null) {
            return QueryResult.messageOnly("No database is currently open.", elapsed(start));
        }
        return QueryResult.messageOnly("Closed database '" + closed + "'.", elapsed(start));
    }

    private QueryResult executeCreateTable(Statement.CreateTable ct, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        List<ColumnMetadata> cols = new ArrayList<>();
        for (Statement.ColumnDef def : ct.columns()) {
            DataType type = DataType.fromName(def.dataType());
            boolean hasDefault = def.defaultValue() != null;
            Object defaultVal = null;
            if (hasDefault) {
                Expression.Literal lit = (Expression.Literal) def.defaultValue();
                defaultVal = type.coerce(lit.value(), def.name());
            }
            cols.add(new ColumnMetadata(def.name(), type, def.primaryKey(), def.unique(), !def.notNull(), hasDefault, defaultVal));
        }
        TableMetadata table = new TableMetadata(ct.tableName(), cols);
        catalog.createTable(db.getName(), table);
        storageManager.openTable(db.getName(), table).flush();
        for (IndexMetadata idx : table.getIndexes()) {
            indexManager.buildAndSave(db.getName(), table, idx);
        }
        return QueryResult.messageOnly("Table '" + table.getName() + "' created.", elapsed(start));
    }

    private QueryResult executeDropTable(Statement.DropTable dt, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata removed = db.requireTable(dt.tableName());
        indexManager.dropTableIndexes(db.getName(), removed);
        storageManager.dropTableFile(db.getName(), removed.getName());
        catalog.dropTable(db.getName(), removed.getName());
        return QueryResult.messageOnly("Table '" + removed.getName() + "' dropped.", elapsed(start));
    }

    private QueryResult executeCreateIndex(Statement.CreateIndex ci, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata table = db.requireTable(ci.tableName());
        IndexMetadata idx = new IndexMetadata(ci.indexName(), table.getName(), ci.columnName(), ci.unique());
        indexManager.buildAndSave(db.getName(), table, idx);
        catalog.createIndex(db.getName(), idx);
        return QueryResult.messageOnly("Index '" + idx.name() + "' created on " + table.getName() + "(" + idx.columnName() + ").", elapsed(start));
    }

    private QueryResult executeDropIndex(Statement.DropIndex di, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        IndexMetadata removed = catalog.dropIndex(db.getName(), di.tableName(), di.indexName());
        indexManager.dropIndex(db.getName(), removed.tableName(), removed.name());
        return QueryResult.messageOnly("Index '" + removed.name() + "' dropped.", elapsed(start));
    }

    // ---- Admin / Inspection ----

    private QueryResult executeShowDatabases(long start) {
        List<Object[]> rows = new ArrayList<>();
        for (DatabaseMetadata db : catalog.getDatabases()) {
            boolean active = db.getName().equalsIgnoreCase(catalog.getCurrentDatabaseName());
            rows.add(new Object[]{db.getName(), db.getTables().size(), active ? "*" : ""});
        }
        return QueryResult.table(List.of("Database", "Tables", "Active"), rows,
                rows.size() + " database(s).", elapsed(start), 0, rows.size(), false, null);
    }

    private QueryResult executeShowTables(long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        List<Object[]> rows = new ArrayList<>();
        for (TableMetadata t : db.getTables()) {
            rows.add(new Object[]{t.getName()});
        }
        return QueryResult.table(List.of("Table (" + db.getName() + ")"), rows,
                rows.size() + " table(s).", elapsed(start), 0, rows.size(), false, null);
    }

    private QueryResult executeShowTableStatus(long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        List<Object[]> rows = new ArrayList<>();
        for (TableMetadata t : db.getTables()) {
            TableFile tf = storageManager.openTable(db.getName(), t);
            int actualRows = tf.scanAll().size();
            String analyzed = t.getLastAnalyzedEpochMillis() > 0
                    ? TS_FMT.format(Instant.ofEpochMilli(t.getLastAnalyzedEpochMillis()))
                    : "Never";
            rows.add(new Object[]{t.getName(), actualRows, tf.getPageCount(), t.getIndexes().size(), analyzed});
        }
        return QueryResult.table(List.of("Table", "Rows", "Pages", "Indexes", "Last Analyzed"), rows,
                rows.size() + " table(s).", elapsed(start), 0, rows.size(), false, null);
    }

    private QueryResult executeShowIndexes(Statement.ShowIndexes si, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata table = db.requireTable(si.tableName());
        List<Object[]> rows = new ArrayList<>();
        for (IndexMetadata idx : table.getIndexes()) {
            BPlusTree tree = indexManager.getOrOpen(db.getName(), table, idx);
            rows.add(new Object[]{idx.name(), idx.columnName(), idx.unique() ? "UNIQUE" : "NON-UNIQUE",
                    "B+TREE", tree.size(), tree.getHeight()});
        }
        return QueryResult.table(List.of("Index", "Column", "Uniqueness", "Type", "Entries", "Height"), rows,
                rows.size() + " index(es).", elapsed(start), 0, rows.size(), false, null);
    }

    private QueryResult executeDescribe(Statement.DescribeTable dt, long start) {
        TableMetadata table = catalog.requireCurrentDatabase().requireTable(dt.tableName());
        List<Object[]> rows = new ArrayList<>();
        for (ColumnMetadata col : table.getColumns()) {
            rows.add(new Object[]{
                    col.name(),
                    col.type().name(),
                    col.nullable() ? "YES" : "NO",
                    col.primaryKey() ? "PRIMARY KEY" : (col.unique() ? "UNIQUE" : ""),
                    col.hasDefault() ? String.valueOf(col.defaultValue()) : ""
            });
        }
        return QueryResult.table(List.of("Column", "Type", "Nullable", "Key", "Default"), rows,
                rows.size() + " column(s).", elapsed(start), 0, rows.size(), false, null);
    }

    private QueryResult executeCountRows(Statement.CountRows cr, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata table = db.requireTable(cr.tableName());
        TableFile tf = storageManager.openTable(db.getName(), table);
        long pagesBefore = tf.getPagesRead();
        long count = tf.scanAll().size();
        long pagesUsed = tf.getPagesRead() - pagesBefore;
        return QueryResult.table(List.of("Table", "RowCount"), List.<Object[]>of(new Object[]{table.getName(), count}),
                count + " row(s) in '" + table.getName() + "'.", elapsed(start), pagesUsed, count, false, null);
    }

    // ---- DML ----

    private QueryResult executeInsert(Statement.Insert ins, String rawSql, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata table = db.requireTable(ins.tableName());
        TableFile tf = storageManager.openTable(db.getName(), table);
        List<ColumnMetadata> schemaCols = table.getColumns();
        List<WalRecord> changes = new ArrayList<>();

        // True WAL-before-data ordering for auto-commit and explicit transactions
        boolean autoTx = !transactionManager.hasActiveTransaction();
        long txId = autoTx ? transactionManager.beginAutoTx() : transactionManager.getActiveTransaction().getTxId();
        boolean committed = false;
        try {
            if (ins.rows().size() > limits.maxInsertBatchRows()) {
                throw new ExecutionException("INSERT batch exceeds maximum allowed rows (" + limits.maxInsertBatchRows() + ")");
            }
            for (List<Expression> exprRow : ins.rows()) {
                Object[] values = new Object[schemaCols.size()];
                boolean[] provided = new boolean[schemaCols.size()];

                if (ins.columns().isEmpty()) {
                    for (int i = 0; i < schemaCols.size(); i++) {
                        Object rawVal = ExpressionEvaluator.evaluate(exprRow.get(i), new RowContext());
                        values[i] = schemaCols.get(i).type().coerce(rawVal, schemaCols.get(i).name());
                        provided[i] = true;
                    }
                } else {
                    for (int i = 0; i < ins.columns().size(); i++) {
                        int colIdx = table.requireColumnIndex(ins.columns().get(i));
                        Object rawVal = ExpressionEvaluator.evaluate(exprRow.get(i), new RowContext());
                        values[colIdx] = schemaCols.get(colIdx).type().coerce(rawVal, schemaCols.get(colIdx).name());
                        provided[colIdx] = true;
                    }
                }

                // Apply defaults and enforce NOT NULL
                for (int i = 0; i < schemaCols.size(); i++) {
                    ColumnMetadata col = schemaCols.get(i);
                    if (!provided[i] && col.hasDefault()) {
                        values[i] = col.defaultValue();
                    }
                    if (values[i] == null && !col.nullable()) {
                        throw new ExecutionException("Column '" + col.name() + "' cannot be NULL");
                    }
                }

                // Validate UNIQUE / PRIMARY KEY constraints via B+ tree indexes
                indexManager.checkUniqueConstraints(db.getName(), table, values, null);

                long rowId = tf.getNextRowId();
                byte[] afterBytes = RecordCodec.encode(table, rowId, values);
                if (afterBytes.length > limits.maxRecordBytes()) {
                    throw new ExecutionException("Record size (" + afterBytes.length + " bytes) exceeds maximum allowed (" + limits.maxRecordBytes() + " bytes)");
                }
                // Log to WAL FIRST before modifying table/index files
                WalRecord rec = transactionManager.logMutation(
                        txId, WalRecord.OpType.INSERT, db.getName(), table.getName(), rowId, null, afterBytes);
                changes.add(rec);

                StoredRecord inserted = tf.insertWithRowId(rowId, values);
                indexManager.onInsert(db.getName(), table, inserted.getRowId(), values);
                transactionManager.checkCrashPoint(TransactionManager.CrashPoint.AFTER_DATA_WRITE);
            }

            if (autoTx) {
                transactionManager.commitAutoTx(txId);
                committed = true;
                historyManager.record("INSERT", db.getName(), table.getName(), summarizeSql(rawSql, "INSERT INTO " + table.getName()), changes);
            }
        } catch (RuntimeException e) {
            if (autoTx && !committed && !(e instanceof TransactionManager.SimulatedCrashException)) {
                transactionManager.abortAutoTx(txId, changes);
            }
            throw e;
        }

        return QueryResult.dml(changes.size() + " row(s) inserted into '" + table.getName() + "'.",
                changes.size(), elapsed(start), 0, 0, false);
    }

    private QueryResult executeSelect(Statement.Select sel, long start) {
        if (sel.tableName() == null) {
            SelectOperator.SelectOutput out = SelectOperator.execute(sel, List.of(new RowContext()), Map.of(), optimizer);
            return QueryResult.table(out.columns(), out.rows(), out.rows().size() + " row(s).", elapsed(start), 0, 0, false, null);
        }

        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata baseTable = db.requireTable(sel.tableName());
        TableFile baseFile = storageManager.openTable(db.getName(), baseTable);
        long pagesBefore = storageManager.getTotalPagesRead();
        QueryPlan plan = optimizer.planSelect(baseTable, sel);

        String baseAlias = sel.tableAlias() != null ? sel.tableAlias() : baseTable.getName();
        ScanResult scan = scanWithOptionalIndex(db.getName(), baseTable, baseAlias, baseFile, sel.where());
        List<RowContext> initialRows = new ArrayList<>(scan.records().size());
        for (StoredRecord rec : scan.records()) {
            RowContext ctx = new RowContext();
            ctx.addTableRow(baseAlias, baseTable, rec.getValues());
            initialRows.add(ctx);
        }

        Map<String, SelectOperator.TableRows> joinTables = new LinkedHashMap<>();
        for (Statement.JoinClause join : sel.joins()) {
            TableMetadata jTable = db.requireTable(join.tableName());
            TableFile jFile = storageManager.openTable(db.getName(), jTable);
            List<Object[]> jRows = jFile.scanAll().stream().map(StoredRecord::getValues).toList();
            joinTables.put(jTable.getName().toLowerCase(Locale.ROOT), new SelectOperator.TableRows(jTable, jRows));
        }

        SelectOperator.SelectOutput output = SelectOperator.execute(sel, baseTable, baseAlias, initialRows, joinTables, optimizer);
        long pagesRead = storageManager.getTotalPagesRead() - pagesBefore;
        return QueryResult.table(output.columns(), output.rows(), output.rows().size() + " row(s) returned.",
                elapsed(start), pagesRead, scan.records().size(), scan.usedIndex(), plan);
    }

    private QueryResult executeUpdate(Statement.Update upd, String rawSql, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata table = db.requireTable(upd.tableName());
        TableFile tf = storageManager.openTable(db.getName(), table);
        long pagesBefore = tf.getPagesRead();

        ScanResult scan = scanWithOptionalIndex(db.getName(), table, table.getName(), tf, upd.where());
        List<StoredRecord> matched = filterRecords(table, scan.records(), upd.where());
        List<WalRecord> changes = new ArrayList<>();

        boolean autoTx = !transactionManager.hasActiveTransaction() && !matched.isEmpty();
        long txId = autoTx ? transactionManager.beginAutoTx()
                : (transactionManager.hasActiveTransaction() ? transactionManager.getActiveTransaction().getTxId() : 0L);
        boolean committed = false;
        try {
            for (StoredRecord rec : matched) {
                Object[] oldVals = rec.getValues();
                Object[] newVals = oldVals.clone();
                RowContext ctx = new RowContext();
                ctx.addTableRow(table.getName(), table, oldVals);

                for (Statement.Assignment assign : upd.assignments()) {
                    int colIdx = table.requireColumnIndex(assign.columnName());
                    ColumnMetadata col = table.getColumns().get(colIdx);
                    Object evaluated = ExpressionEvaluator.evaluate(assign.value(), ctx);
                    Object coerced = col.type().coerce(evaluated, col.name());
                    if (coerced == null && !col.nullable()) {
                        throw new ExecutionException("Column '" + col.name() + "' cannot be NULL");
                    }
                    newVals[colIdx] = coerced;
                }

                indexManager.checkUniqueConstraints(db.getName(), table, newVals, rec.getRowId());

                byte[] beforeBytes = RecordCodec.encode(table, rec.getRowId(), oldVals);
                byte[] afterBytes = RecordCodec.encode(table, rec.getRowId(), newVals);
                if (afterBytes.length > limits.maxRecordBytes()) {
                    throw new ExecutionException("Updated record size (" + afterBytes.length + " bytes) exceeds maximum allowed (" + limits.maxRecordBytes() + " bytes)");
                }
                WalRecord walRec = transactionManager.logMutation(
                        txId, WalRecord.OpType.UPDATE, db.getName(), table.getName(), rec.getRowId(), beforeBytes, afterBytes);
                changes.add(walRec);

                tf.update(rec.getRecordId(), rec.getRowId(), newVals);
                indexManager.onUpdate(db.getName(), table, rec.getRowId(), oldVals, newVals);
                transactionManager.checkCrashPoint(TransactionManager.CrashPoint.AFTER_DATA_WRITE);
            }

            if (autoTx) {
                transactionManager.commitAutoTx(txId);
                committed = true;
                historyManager.record("UPDATE", db.getName(), table.getName(), summarizeSql(rawSql, "UPDATE " + table.getName()), changes);
            }
        } catch (RuntimeException e) {
            if (autoTx && !committed && !(e instanceof TransactionManager.SimulatedCrashException)) {
                transactionManager.abortAutoTx(txId, changes);
            }
            throw e;
        }

        long pagesRead = tf.getPagesRead() - pagesBefore;
        return QueryResult.dml(changes.size() + " row(s) updated in '" + table.getName() + "'.",
                changes.size(), elapsed(start), pagesRead, scan.records().size(), scan.usedIndex());
    }

    private QueryResult executeDelete(Statement.Delete del, String rawSql, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata table = db.requireTable(del.tableName());
        TableFile tf = storageManager.openTable(db.getName(), table);
        long pagesBefore = tf.getPagesRead();

        ScanResult scan = scanWithOptionalIndex(db.getName(), table, table.getName(), tf, del.where());
        List<StoredRecord> matched = filterRecords(table, scan.records(), del.where());
        List<WalRecord> changes = new ArrayList<>();

        boolean autoTx = !transactionManager.hasActiveTransaction() && !matched.isEmpty();
        long txId = autoTx ? transactionManager.beginAutoTx()
                : (transactionManager.hasActiveTransaction() ? transactionManager.getActiveTransaction().getTxId() : 0L);
        boolean committed = false;
        try {
            for (StoredRecord rec : matched) {
                byte[] beforeBytes = RecordCodec.encode(table, rec.getRowId(), rec.getValues());
                WalRecord walRec = transactionManager.logMutation(
                        txId, WalRecord.OpType.DELETE, db.getName(), table.getName(), rec.getRowId(), beforeBytes, null);
                changes.add(walRec);

                tf.delete(rec.getRecordId());
                indexManager.onDelete(db.getName(), table, rec.getRowId(), rec.getValues());
                transactionManager.checkCrashPoint(TransactionManager.CrashPoint.AFTER_DATA_WRITE);
            }

            if (autoTx) {
                transactionManager.commitAutoTx(txId);
                committed = true;
                historyManager.record("DELETE", db.getName(), table.getName(), summarizeSql(rawSql, "DELETE FROM " + table.getName()), changes);
            }
        } catch (RuntimeException e) {
            if (autoTx && !committed && !(e instanceof TransactionManager.SimulatedCrashException)) {
                transactionManager.abortAutoTx(txId, changes);
            }
            throw e;
        }

        long pagesRead = tf.getPagesRead() - pagesBefore;
        return QueryResult.dml(changes.size() + " row(s) deleted from '" + table.getName() + "'.",
                changes.size(), elapsed(start), pagesRead, scan.records().size(), scan.usedIndex());
    }

    // ---- Transactions ----

    private QueryResult executeBegin(long start) {
        Transaction tx = transactionManager.begin();
        return QueryResult.messageOnly("Transaction #" + tx.getTxId() + " started (isolation: READ COMMITTED).", elapsed(start));
    }

    private QueryResult executeCommit(long start) {
        Transaction active = transactionManager.getActiveTransaction();
        List<WalRecord> txRecords = active != null ? active.getRecords() : List.of();
        long txId = transactionManager.commit();
        if (!txRecords.isEmpty()) {
            String dbName = txRecords.get(0).dbName();
            String tableName = txRecords.get(0).tableName();
            historyManager.record("TX_COMMIT", dbName, tableName, "COMMIT transaction #" + txId, txRecords);
        }
        return QueryResult.messageOnly("Transaction #" + txId + " committed (" + txRecords.size() + " change(s)).", elapsed(start));
    }

    private QueryResult executeRollback(long start) {
        int reverted = transactionManager.rollback();
        return QueryResult.messageOnly("Transaction rolled back (" + reverted + " change(s) reverted).", elapsed(start));
    }

    // ---- Safety, History & Undo ----

    private QueryResult executePreview(Statement.Preview preview, long start) {
        Statement target = preview.target();
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        if (target instanceof Statement.Delete del) {
            TableMetadata table = db.requireTable(del.tableName());
            TableFile tf = storageManager.openTable(db.getName(), table);
            ScanResult scan = scanWithOptionalIndex(db.getName(), table, table.getName(), tf, del.where());
            List<StoredRecord> matched = filterRecords(table, scan.records(), del.where());
            List<String> cols = table.getColumns().stream().map(ColumnMetadata::name).toList();
            List<Object[]> rows = matched.stream().map(StoredRecord::getValues).toList();
            return QueryResult.table(cols, rows,
                    "PREVIEW DELETE: " + rows.size() + " row(s) would be deleted from '" + table.getName() + "'. No changes made.",
                    elapsed(start), 0, scan.records().size(), scan.usedIndex(), null);
        }
        if (target instanceof Statement.Update upd) {
            TableMetadata table = db.requireTable(upd.tableName());
            TableFile tf = storageManager.openTable(db.getName(), table);
            ScanResult scan = scanWithOptionalIndex(db.getName(), table, table.getName(), tf, upd.where());
            List<StoredRecord> matched = filterRecords(table, scan.records(), upd.where());
            List<String> cols = table.getColumns().stream().map(ColumnMetadata::name).toList();
            List<Object[]> rows = matched.stream().map(StoredRecord::getValues).toList();
            return QueryResult.table(cols, rows,
                    "PREVIEW UPDATE: " + rows.size() + " row(s) would be updated in '" + table.getName() + "'. No changes made.",
                    elapsed(start), 0, scan.records().size(), scan.usedIndex(), null);
        }
        throw new ExecutionException("PREVIEW currently supports DELETE and UPDATE statements.");
    }

    private QueryResult executeShowHistory(long start) {
        List<HistoryEntry> entries = historyManager.getEntries();
        List<Object[]> rows = new ArrayList<>(entries.size());
        for (HistoryEntry e : entries) {
            rows.add(new Object[]{
                    e.getOperationId(),
                    TS_FMT.format(Instant.ofEpochMilli(e.getTimestampEpochMillis())),
                    e.getOperationType(),
                    e.getDbName() + (e.getTableName().isEmpty() ? "" : "." + e.getTableName()),
                    e.getChanges().size(),
                    e.isUndone() ? "UNDONE" : (e.isUndoable() ? "APPLIED" : "N/A"),
                    e.getStatementSummary()
            });
        }
        return QueryResult.table(List.of("ID", "Timestamp", "Op", "Target", "Rows", "Status", "Statement"),
                rows, rows.size() + " history entry(ies).", elapsed(start), 0, rows.size(), false, null);
    }

    private QueryResult executeUndo(Statement.Undo undo, long start) {
        if (transactionManager.hasActiveTransaction()) {
            throw new ExecutionException("Cannot UNDO while a transaction is active. Run ROLLBACK or COMMIT first.");
        }
        HistoryEntry entry;
        if (undo.operationId() == null) {
            entry = historyManager.findLastUndoable()
                    .orElseThrow(() -> new ExecutionException("No undoable operations found in history."));
        } else {
            entry = historyManager.findById(undo.operationId())
                    .orElseThrow(() -> new ExecutionException("History operation #" + undo.operationId() + " not found."));
            if (entry.isUndone()) {
                throw new ExecutionException("Operation #" + entry.getOperationId() + " has already been undone.");
            }
            if (!entry.isUndoable()) {
                throw new ExecutionException("Operation #" + entry.getOperationId() + " cannot be undone.");
            }
        }

        // Pre-flight conflict detection: refuse to silently overwrite newer conflicting changes
        List<WalRecord> changes = entry.getChanges();
        precheckUndoConflicts(changes);

        long txId = transactionManager.beginAutoTx();
        List<WalRecord> compensating = new ArrayList<>();
        int reverted = 0;
        for (int i = changes.size() - 1; i >= 0; i--) {
            WalRecord orig = changes.get(i);
            WalRecord.OpType clrOp = switch (orig.opType()) {
                case INSERT -> WalRecord.OpType.DELETE;
                case DELETE -> WalRecord.OpType.INSERT;
                case UPDATE -> WalRecord.OpType.UPDATE;
                default -> null;
            };
            if (clrOp != null) {
                compensating.add(transactionManager.logMutation(
                        txId, clrOp, orig.dbName(), orig.tableName(), orig.rowId(),
                        orig.afterImage(), orig.beforeImage()));
            }
            if (transactionManager.undoRecord(orig)) {
                reverted++;
            }
        }
        transactionManager.commitAutoTx(txId);
        historyManager.markUndone(entry);
        return QueryResult.dml("Undid operation #" + entry.getOperationId() + " (" + entry.getOperationType()
                + "): " + reverted + " row change(s) reverted.", reverted, elapsed(start), 0, 0, false);
    }

    private void precheckUndoConflicts(List<WalRecord> changes) {
        for (int i = changes.size() - 1; i >= 0; i--) {
            WalRecord r = changes.get(i);
            DatabaseMetadata db = catalog.findDatabase(r.dbName())
                    .orElseThrow(() -> new ExecutionException("Cannot UNDO: database '" + r.dbName() + "' no longer exists."));
            TableMetadata table = db.findTable(r.tableName())
                    .orElseThrow(() -> new ExecutionException("Cannot UNDO: table '" + r.dbName() + "." + r.tableName() + "' no longer exists."));
            TableFile tf = storageManager.openTable(db.getName(), table);

            switch (r.opType()) {
                case INSERT -> {
                    Optional<StoredRecord> current = tf.findByRowId(r.rowId());
                    if (current.isEmpty()) {
                        throw new ExecutionException("Cannot UNDO INSERT: rowId " + r.rowId()
                                + " in '" + table.getName() + "' was already deleted or modified by a later operation.");
                    }
                    byte[] currentBytes = RecordCodec.encode(table, r.rowId(), current.get().getValues());
                    if (r.afterImage().length > 0 && !java.util.Arrays.equals(currentBytes, r.afterImage())) {
                        throw new ExecutionException("Cannot UNDO INSERT: rowId " + r.rowId()
                                + " in '" + table.getName() + "' was modified by a newer operation.");
                    }
                }
                case UPDATE -> {
                    Optional<StoredRecord> current = tf.findByRowId(r.rowId());
                    if (current.isEmpty()) {
                        throw new ExecutionException("Cannot UNDO UPDATE: rowId " + r.rowId()
                                + " in '" + table.getName() + "' no longer exists.");
                    }
                    byte[] currentBytes = RecordCodec.encode(table, r.rowId(), current.get().getValues());
                    if (r.afterImage().length > 0 && !java.util.Arrays.equals(currentBytes, r.afterImage())) {
                        throw new ExecutionException("Cannot UNDO UPDATE: rowId " + r.rowId()
                                + " in '" + table.getName() + "' was modified by a newer operation. Undo the newer operation first.");
                    }
                    if (r.beforeImage().length > 0) {
                        Object[] oldVals = RecordCodec.decode(table, r.beforeImage()).values();
                        indexManager.checkUniqueConstraints(db.getName(), table, oldVals, r.rowId());
                    }
                }
                case DELETE -> {
                    if (tf.findByRowId(r.rowId()).isPresent()) {
                        throw new ExecutionException("Cannot UNDO DELETE: rowId " + r.rowId()
                                + " already exists in '" + table.getName() + "'.");
                    }
                    if (r.beforeImage().length > 0) {
                        Object[] oldVals = RecordCodec.decode(table, r.beforeImage()).values();
                        indexManager.checkUniqueConstraints(db.getName(), table, oldVals, null);
                    }
                }
                default -> {
                    // non-mutation record
                }
            }
        }
    }

    // ---- Diagnostics & Optimizer ----

    private QueryResult executeExplain(Statement.Explain explain, long start) {
        if (explain.target() instanceof Statement.Select sel && sel.tableName() != null) {
            TableMetadata table = catalog.requireCurrentDatabase().requireTable(sel.tableName());
            QueryPlan plan = optimizer.planSelect(table, sel);
            List<Object[]> rows = new ArrayList<>();
            for (String line : plan.format().split("\n")) {
                rows.add(new Object[]{line});
            }
            return QueryResult.table(List.of("Execution Plan"), rows,
                    "Plan generated (usesIndex=" + plan.usesIndex() + ").", elapsed(start), 0, 0, plan.usesIndex(), plan);
        }
        throw new ExecutionException("EXPLAIN currently supports SELECT statements targeting a table.");
    }

    private QueryResult executeProfile(Statement.Profile profile, String rawSql, long start) {
        QueryResult res = execute(profile.target(), rawSql);
        List<Object[]> rows = new ArrayList<>();
        rows.add(new Object[]{"Execution Time", String.format("%.3f ms", res.getExecutionMillis())});
        rows.add(new Object[]{"Rows Returned / Affected", res.affectedRows()});
        rows.add(new Object[]{"Rows Scanned", res.rowsScanned()});
        rows.add(new Object[]{"Data Pages Read", res.pagesRead()});
        rows.add(new Object[]{"Index Used", res.usedIndex() ? "YES" : "NO (SeqScan)"});
        if (res.plan() != null) {
            rows.add(new Object[]{"Plan Root", res.plan().operator() + " (" + res.plan().details() + ")"});
        }
        return QueryResult.table(List.of("Metric", "Measured Value"), rows,
                "PROFILE complete: " + res.message(), res.executionNanos(), res.pagesRead(), res.rowsScanned(), res.usedIndex(), res.plan());
    }

    private QueryResult executeAnalyze(Statement.AnalyzeTable at, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata table = db.requireTable(at.tableName());
        TableFile tf = storageManager.openTable(db.getName(), table);
        List<StoredRecord> allRows = tf.scanAll();

        Map<String, Long> distinctCounts = new LinkedHashMap<>();
        List<ColumnMetadata> cols = table.getColumns();
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < cols.size(); i++) {
            Set<Object> distinct = new HashSet<>();
            for (StoredRecord rec : allRows) {
                if (rec.getValue(i) != null) {
                    distinct.add(rec.getValue(i));
                }
            }
            distinctCounts.put(cols.get(i).name().toLowerCase(Locale.ROOT), (long) distinct.size());
            rows.add(new Object[]{cols.get(i).name(), allRows.size(), distinct.size()});
        }
        table.updateStatistics(allRows.size(), distinctCounts, System.currentTimeMillis());
        catalog.save();

        return QueryResult.table(List.of("Column", "Rows", "DistinctValues"), rows,
                "Analyzed table '" + table.getName() + "': " + allRows.size() + " row(s), " + tf.getPageCount() + " page(s).",
                elapsed(start), tf.getPageCount(), allRows.size(), false, null);
    }

    private QueryResult executeCheckDatabase(long start) {
        IntegrityChecker.IntegrityReport report = IntegrityChecker.check(catalog, storageManager, limits);
        List<Object[]> rows = new ArrayList<>();
        if (report.isHealthy()) {
            rows.add(new Object[]{"DATABASE", "OK", report.databasesChecked() + " db(s), "
                    + report.tablesChecked() + " table(s), " + report.indexesChecked() + " index(es) verified."});
        } else {
            for (IntegrityChecker.Issue issue : report.issues()) {
                rows.add(new Object[]{issue.scope(), issue.severity(), issue.message()});
            }
        }
        String msg = report.isHealthy()
                ? "Integrity check PASSED (read-only)."
                : "Integrity check FAILED: " + report.issues().size() + " issue(s) found (read-only; no data modified).";
        return QueryResult.table(List.of("Scope", "Status", "Details"), rows, msg,
                elapsed(start), 0, 0, false, null);
    }

    private QueryResult executeReindex(Statement.ReindexTable rt, long start) {
        DatabaseMetadata db = catalog.requireCurrentDatabase();
        TableMetadata table = db.requireTable(rt.tableName());
        int rebuilt = 0;
        for (IndexMetadata idx : table.getIndexes()) {
            indexManager.buildAndSave(db.getName(), table, idx);
            rebuilt++;
        }
        return QueryResult.dml("Rebuilt " + rebuilt + " index(es) on table '" + table.getName() + "'.",
                rebuilt, elapsed(start), 0, 0, false);
    }

    // ---- Internal Helpers ----

    private record ScanResult(List<StoredRecord> records, boolean usedIndex) {
    }

    private ScanResult scanWithOptionalIndex(String dbName, TableMetadata table, String tableAlias, TableFile tf, Expression where) {
        Optional<QueryOptimizer.IndexLookup> lookupOpt = optimizer.findIndexLookup(table, tableAlias, where);
        if (lookupOpt.isPresent()) {
            QueryOptimizer.IndexLookup lookup = lookupOpt.get();
            BPlusTree tree = indexManager.getOrOpen(dbName, table, lookup.index());
            ColumnMetadata col = table.getColumn(lookup.index().columnName());
            Object low = lookup.lowKey() != null ? col.type().coerce(lookup.lowKey(), col.name()) : null;
            Object high = lookup.highKey() != null ? col.type().coerce(lookup.highKey(), col.name()) : null;

            List<Long> rowIds = lookup.exact()
                    ? tree.find(low)
                    : tree.range(low, lookup.lowInclusive(), high, lookup.highInclusive());

            List<StoredRecord> results = new ArrayList<>(rowIds.size());
            for (Long rowId : rowIds) {
                tf.findByRowId(rowId).ifPresent(results::add);
            }
            return new ScanResult(results, true);
        }
        return new ScanResult(tf.scanAll(), false);
    }

    private List<StoredRecord> filterRecords(TableMetadata table, List<StoredRecord> records, Expression where) {
        if (where == null) {
            return records;
        }
        List<StoredRecord> matched = new ArrayList<>();
        for (StoredRecord rec : records) {
            RowContext ctx = new RowContext();
            ctx.addTableRow(table.getName(), table, rec.getValues());
            if (ExpressionEvaluator.evaluateCondition(where, ctx)) {
                matched.add(rec);
            }
        }
        return matched;
    }

    private long elapsed(long startNanos) {
        return Math.max(0L, System.nanoTime() - startNanos);
    }

    private String summarizeSql(String rawSql, String fallback) {
        if (rawSql == null || rawSql.isBlank()) {
            return fallback;
        }
        String singleLine = rawSql.replaceAll("\\s+", " ").trim();
        return singleLine.length() > 64 ? singleLine.substring(0, 61) + "..." : singleLine;
    }
}
