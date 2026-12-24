package com.filza.engine;

import com.filza.catalog.Catalog;
import com.filza.execution.QueryExecutor;
import com.filza.execution.QueryResult;
import com.filza.history.HistoryManager;
import com.filza.sql.ast.Statement;
import com.filza.sql.parser.Parser;
import com.filza.storage.StorageManager;
import com.filza.storage.index.IndexManager;
import com.filza.transaction.TransactionManager;
import com.filza.transaction.wal.WriteAheadLog;

import java.util.ArrayList;
import java.util.List;

/**
 * Core FilzaDB engine coordinator, usable independently of the CLI shell.
 * <p>
 * Wires together the persistent {@link Catalog}, page-based {@link StorageManager},
 * B+ tree {@link IndexManager}, WAL-backed {@link TransactionManager},
 * persistent {@link HistoryManager}, and {@link QueryExecutor}.
 * </p>
 */
public class DatabaseEngine {

    private final EngineConfig config;
    private boolean running;
    private Catalog catalog;
    private StorageManager storageManager;
    private IndexManager indexManager;
    private TransactionManager transactionManager;
    private HistoryManager historyManager;
    private QueryExecutor queryExecutor;
    private TransactionManager.RecoveryReport lastRecoveryReport;

    public DatabaseEngine() {
        this(EngineConfig.defaultConfig());
    }

    public DatabaseEngine(EngineConfig config) {
        this.config = config;
    }

    public void start() {
        if (running) {
            return;
        }

        this.catalog = new Catalog(config.dataDirectory());
        this.catalog.load();

        this.storageManager = new StorageManager(config.dataDirectory());
        this.indexManager = new IndexManager(storageManager);
        WriteAheadLog wal = new WriteAheadLog(config.dataDirectory());
        this.transactionManager = new TransactionManager(wal, catalog, storageManager, indexManager);
        this.historyManager = new HistoryManager(config.dataDirectory());
        this.historyManager.load();

        // Perform WAL crash recovery before accepting queries
        this.lastRecoveryReport = transactionManager.recover();

        this.queryExecutor = new QueryExecutor(catalog, storageManager, indexManager, transactionManager, historyManager);
        this.running = true;

        System.out.println();
        System.out.println("FilzaDB Engine initialized.");
        System.out.println("Storage engine: Active (" + config.dataDirectory().toAbsolutePath().normalize() + ")");
        System.out.println("Query language: FSQL");
        if (lastRecoveryReport.redoneOperations() > 0 || lastRecoveryReport.undoneOperations() > 0) {
            System.out.println("Recovery: redone=" + lastRecoveryReport.redoneOperations()
                    + ", undone=" + lastRecoveryReport.undoneOperations());
        }
        System.out.println();
    }

    /**
     * Parses and executes one or more semicolon-separated FSQL statements.
     */
    public List<QueryResult> execute(String sql) {
        if (!running) {
            throw new IllegalStateException("DatabaseEngine is not running");
        }
        List<Statement> statements = Parser.parse(sql);
        List<QueryResult> results = new ArrayList<>(statements.size());
        for (Statement stmt : statements) {
            results.add(queryExecutor.execute(stmt, sql));
        }
        return results;
    }

    /**
     * Parses and executes a single FSQL statement.
     */
    public QueryResult executeSingle(String sql) {
        List<QueryResult> results = execute(sql);
        if (results.isEmpty()) {
            return QueryResult.messageOnly("No statement executed.", 0L);
        }
        return results.get(results.size() - 1);
    }

    public void shutdown() {
        if (!running) {
            return;
        }
        System.out.println();
        System.out.println("Shutting down FilzaDB...");

        if (transactionManager != null && transactionManager.hasActiveTransaction()) {
            transactionManager.rollback();
        }
        if (transactionManager != null) {
            transactionManager.checkpoint();
            transactionManager.close();
        } else {
            if (storageManager != null) {
                storageManager.flushAll();
            }
            if (indexManager != null) {
                indexManager.flushAll();
            }
            if (catalog != null) {
                catalog.save();
            }
        }
        if (storageManager != null) {
            storageManager.close();
        }
        running = false;

        System.out.println("FilzaDB stopped successfully.");
    }

    public boolean isRunning() {
        return running;
    }

    public String getCurrentDatabaseName() {
        return catalog != null ? catalog.getCurrentDatabaseName() : null;
    }

    public boolean hasActiveTransaction() {
        return transactionManager != null && transactionManager.hasActiveTransaction();
    }

    public EngineConfig getConfig() {
        return config;
    }

    public TransactionManager.RecoveryReport getLastRecoveryReport() {
        return lastRecoveryReport;
    }
}
