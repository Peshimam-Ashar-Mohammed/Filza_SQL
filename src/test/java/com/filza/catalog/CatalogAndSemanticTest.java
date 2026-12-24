package com.filza.catalog;

import com.filza.semantic.SemanticAnalyzer;
import com.filza.semantic.SemanticException;
import com.filza.sql.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogAndSemanticTest {

    @TempDir
    Path tempDir;

    @Test
    void persistsAndReloadsCatalogAcrossRestarts() {
        Catalog catalog = new Catalog(tempDir);
        catalog.createDatabase("filza");
        catalog.useDatabase("filza");

        TableMetadata users = new TableMetadata("users", List.of(
                new ColumnMetadata("id", DataType.INT, true, true, false, false, null),
                new ColumnMetadata("name", DataType.TEXT, false, false, false, false, null),
                new ColumnMetadata("age", DataType.INT, false, false, true, true, 18)
        ));
        catalog.createTable("filza", users);

        Catalog reloaded = new Catalog(tempDir);
        reloaded.load();

        assertEquals("filza", reloaded.getCurrentDatabaseName());
        TableMetadata loadedUsers = reloaded.requireCurrentDatabase().requireTable("USERS");
        assertEquals("users", loadedUsers.getName());
        assertEquals(3, loadedUsers.getColumns().size());
        assertTrue(loadedUsers.getColumn("id").primaryKey());
        assertFalse(loadedUsers.getColumn("id").nullable());
        assertEquals(18, loadedUsers.getColumn("age").defaultValue());
        // PK auto-index persisted
        assertEquals(1, loadedUsers.getIndexes().size());
        assertTrue(loadedUsers.findIndexForColumn("id").isPresent());
    }

    @Test
    void detectsCorruptCatalogChecksum() throws Exception {
        Catalog catalog = new Catalog(tempDir);
        catalog.createDatabase("filza");

        Path file = catalog.getCatalogFile();
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length - 1] ^= 0x55; // flip checksum byte
        Files.write(file, bytes);

        Catalog reloaded = new Catalog(tempDir);
        CatalogException ex = assertThrows(CatalogException.class, reloaded::load);
        assertTrue(ex.getMessage().contains("CRC32"));
    }

    @Test
    void validatesSemanticRules() {
        Catalog catalog = new Catalog(tempDir);
        SemanticAnalyzer analyzer = new SemanticAnalyzer(catalog);

        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("CREATE TABLE t (id INT);").get(0)));

        catalog.createDatabase("filza");
        catalog.useDatabase("filza");

        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("CREATE DATABASE FILZA;").get(0)));
        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("CREATE TABLE bad (a INT, A TEXT);").get(0)));
        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("CREATE TABLE bad (a INT PRIMARY KEY, b INT PRIMARY KEY);").get(0)));
        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("CREATE TABLE bad (a INT DEFAULT 'oops');").get(0)));

        catalog.createTable("filza", new TableMetadata("users", List.of(
                new ColumnMetadata("id", DataType.INT, true, true, false, false, null),
                new ColumnMetadata("name", DataType.TEXT, false, false, false, false, null)
        )));

        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("INSERT INTO users VALUES (1);").get(0)));
        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("INSERT INTO users (missing) VALUES (1);").get(0)));
        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("UPDATE users SET id = NULL WHERE id = 1;").get(0)));
        assertThrows(SemanticException.class,
                () -> analyzer.validate(Parser.parse("SELECT * FROM users HAVING id > 1;").get(0)));

        // Valid statement passes
        analyzer.validate(Parser.parse("INSERT INTO users VALUES (1, 'Ashar');").get(0));
        analyzer.validate(Parser.parse("SELECT COUNT(*) FROM users HAVING COUNT(*) > 0;").get(0));
        assertNotNull(catalog.requireCurrentDatabase().requireTable("users"));
    }
}
