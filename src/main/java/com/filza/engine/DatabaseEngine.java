package com.filza.engine;

import com.filza.catalog.Catalog;
import com.filza.execution.QueryExecutor;
import com.filza.execution.QueryResult;
import com.filza.history.HistoryManager;
import com.filza.sql.ast.Statement;
import com.filza.sql.parser.Parser;
import com.filza.storage.IntegrityChecker;
import com.filza.storage.StorageManager;
import com.filza.storage.index.IndexManager;
import com.filza.transaction.TransactionManager;
import com.filza.transaction.wal.WriteAheadLog;

import java.util.ArrayList;
import java.util.List;

/**
 * Core FilzaDB engine coordinator, usable independently of the CLI shell.
 * <p>
 * Single-writer local embedded engine acquiring an exclusive process-level
 * {@link DatabaseLock} on the configured data directory and serializing all
 * operations via instance synchronization.
 * </p>
 */
public class DatabaseEngine implements AutoCloseable {

    private final EngineConfig config;
    private boolean running;
    private DatabaseLock databaseLock;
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

    public synchronized void start() {
        if (running) {
            return;
        }

        // Acquire exclusive process lock before reading or modifying any database file
        DatabaseLock lock = DatabaseLock.acquire(config.dataDirectory());
        try {
            Catalog cat = new Catalog(config.dataDirectory(), config.limits());
            cat.load();

            StorageManager storage = new StorageManager(config.dataDirectory());
            IndexManager indexes = new IndexManager(storage);
            WriteAheadLog wal = new WriteAheadLog(config.dataDirectory(), config.limits());
            TransactionManager txManager = new TransactionManager(wal, cat, storage, indexes);
            HistoryManager history = new HistoryManager(config.dataDirectory(), config.limits());
            history.load();

            // Perform WAL crash recovery before accepting queries
            TransactionManager.RecoveryReport recovery = txManager.recover();

            this.databaseLock = lock;
            this.catalog = cat;
            this.storageManager = storage;
            this.indexManager = indexes;
            this.transactionManager = txManager;
            this.historyManager = history;
            this.lastRecoveryReport = recovery;
            this.queryExecutor = new QueryExecutor(cat, storage, indexes, txManager, history, config.limits());
            this.running = true;

            if (!config.quiet()) {
                System.out.println();
                System.out.println("FilzaDB Engine initialized.");
                System.out.println("Storage engine: Active (" + config.dataDirectory().toAbsolutePath().normalize() + ")");
                System.out.println("Query language: FSQL");
                if (recovery.redoneOperations() > 0 || recovery.undoneOperations() > 0) {
                    System.out.println("Recovery: redone=" + recovery.redoneOperations()
                            + ", undone=" + recovery.undoneOperations());
                }
                System.out.println();
            }
        } catch (RuntimeException e) {
            // Release all acquired resources deterministically if startup fails
            safeCloseQuietly();
            lock.close();
            throw e;
        }
    }

    /**
     * Parses and executes one or more semicolon-separated FSQL statements.
     */
    public synchronized List<QueryResult> execute(String sql) {
        ensureRunning();
        if (sql == null) {
            throw new IllegalArgumentException("SQL statement must not be null");
        }
        if (sql.length() > config.limits().maxQueryLength()) {
            throw new IllegalArgumentException("Query length (" + sql.length()
                    + ") exceeds maximum allowed (" + config.limits().maxQueryLength() + " chars)");
        }
        List<Statement> statements = Parser.parse(sql, config.limits());
        List<QueryResult> results = new ArrayList<>(statements.size());
        for (Statement stmt : statements) {
            results.add(queryExecutor.execute(stmt, sql));
        }
        return results;
    }

    /**
     * Parses and executes a single FSQL statement.
     */
    public synchronized QueryResult executeSingle(String sql) {
        List<QueryResult> results = execute(sql);
        if (results.isEmpty()) {
            return QueryResult.messageOnly("No statement executed.", 0L);
        }
        return results.get(results.size() - 1);
    }

    /**
     * Runs a strictly read-only integrity check across catalog, table files, and B+ tree indexes.
     */
    public synchronized IntegrityChecker.IntegrityReport checkDatabase() {
        ensureRunning();
        return IntegrityChecker.check(catalog, storageManager, config.limits());
    }

    public synchronized void shutdown() {
        if (!running) {
            return;
        }
        if (!config.quiet()) {
            System.out.println();
            System.out.println("Shutting down FilzaDB...");
        }

        try {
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
        } finally {
            if (storageManager != null) {
                storageManager.close();
            }
            if (databaseLock != null) {
                databaseLock.close();
                databaseLock = null;
            }
            running = false;
        }

        if (!config.quiet()) {
            System.out.println("FilzaDB stopped successfully.");
        }
    }

    @Override
    public void close() {
        shutdown();
    }

    /**
     * Simulates an abrupt ungraceful stop WITHOUT rolling back or checkpointing WAL.
     * Intended strictly for crash-recovery testing.
     */
    public synchronized void forceCloseForCrashTest() {
        if (storageManager != null) {
            storageManager.close();
        }
        if (transactionManager != null) {
            transactionManager.close();
        }
        if (databaseLock != null) {
            databaseLock.close();
            databaseLock = null;
        }
        running = false;
    }

    /** Exposes the transaction manager for deterministic crash-injection testing. */
    public synchronized TransactionManager getTransactionManager() {
        ensureRunning();
        return transactionManager;
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized String getCurrentDatabaseName() {
        return catalog != null ? catalog.getCurrentDatabaseName() : null;
    }

    public synchronized boolean hasActiveTransaction() {
        return transactionManager != null && transactionManager.hasActiveTransaction();
    }

    public EngineConfig getConfig() {
        return config;
    }

    public synchronized TransactionManager.RecoveryReport getLastRecoveryReport() {
        return lastRecoveryReport;
    }

    private void ensureRunning() {
        if (!running) {
            throw new IllegalStateException("DatabaseEngine is not running");
        }
    }

    private void safeCloseQuietly() {
        if (transactionManager != null) {
            try {
                transactionManager.close();
            } catch (RuntimeException ignored) {
                // Suppress secondary cleanup error so original startup error propagates
            }
            transactionManager = null;
        }
        if (storageManager != null) {
            try {
                storageManager.close();
            } catch (RuntimeException ignored) {
                // Suppress secondary cleanup error so original startup error propagates
            }
            storageManager = null;
        }
    }
}
