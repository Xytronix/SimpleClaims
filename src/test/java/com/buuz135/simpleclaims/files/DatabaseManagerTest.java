package com.buuz135.simpleclaims.files;

import com.buuz135.simpleclaims.util.FileUtils;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Options;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DatabaseManagerTest {

    @TempDir
    Path directory;
    private DatabaseManager database;
    private Connection otherProcess;

    @BeforeEach
    void open() throws Exception {
        if (Options.getOptionSet() == null) Options.parse(new String[]{"--universe", directory.toString()});
        FileUtils.MAIN_PATH = directory.toString();
        FileUtils.DATABASE_PATH = directory.resolve("SimpleClaims.db").toString();
        database = new DatabaseManager(HytaleLogger.getLogger());
        otherProcess = DriverManager.getConnection("jdbc:sqlite:" + FileUtils.DATABASE_PATH);
    }

    @AfterEach
    void close() throws Exception {
        otherProcess.close();
        database.close();
    }

    @Test
    void batchesAroundALockedCommitAreAllSaved() throws Exception {
        otherProcess.setAutoCommit(false);
        savedNames();
        database.runInTransaction(List.of(save("first")));
        otherProcess.rollback();
        otherProcess.setAutoCommit(true);

        database.runInTransaction(List.of(save("second")));
        database.runInTransaction(List.of(save("third")));

        assertEquals(Set.of("first", "second", "third"), savedNames());
    }

    @Test
    void batchRunWhileAnotherProcessWritesIsSavedLater() throws Exception {
        execute("BEGIN IMMEDIATE");
        database.runInTransaction(List.of(save("first")));
        execute("ROLLBACK");

        database.runInTransaction(List.of(save("second")));

        assertEquals(Set.of("first", "second"), savedNames());
    }

    @Test
    void batchRolledBackBySqliteIsSavedLater() throws Exception {
        // Same effect as a full disk: SQLite ends the whole transaction inside a write
        execute("CREATE TRIGGER disk_full BEFORE INSERT ON name_cache WHEN NEW.name = 'second' BEGIN SELECT RAISE(ROLLBACK, 'full'); END");
        database.runInTransaction(List.of(save("first"), save("second")));
        execute("DROP TRIGGER disk_full");

        database.runInTransaction(List.of(save("third")));

        assertEquals(Set.of("first", "second", "third"), savedNames());
    }

    @Test
    void closeSavesABatchWhoseCommitFailed() throws Exception {
        otherProcess.setAutoCommit(false);
        savedNames();
        database.runInTransaction(List.of(save("first")));
        otherProcess.rollback();
        otherProcess.setAutoCommit(true);

        database.close();

        assertEquals(Set.of("first"), savedNames());
    }

    @Test
    void failingTaskOnlyLosesItself() throws Exception {
        database.runInTransaction(List.of(
                save("before"),
                () -> {
                    save("undone").run();
                    throw new IllegalStateException("broken save");
                },
                save("after")));

        assertEquals(Set.of("before", "after"), savedNames());
    }

    @Test
    void flushWithoutADatabaseDoesNotThrow() throws Exception {
        FileUtils.DATABASE_PATH = Files.createDirectory(directory.resolve("not-a-file")).toString();
        var broken = new DatabaseManager(HytaleLogger.getLogger());

        assertDoesNotThrow(() -> broken.runInTransaction(List.of(save("lost"))));
        assertDoesNotThrow(broken::close);
    }

    private Runnable save(String name) {
        return () -> database.saveNameCache(UUID.randomUUID(), name, 1, 0);
    }

    private void execute(String sql) throws SQLException {
        try (var statement = otherProcess.createStatement()) {
            statement.execute(sql);
        }
    }

    private Set<String> savedNames() throws SQLException {
        try (var statement = otherProcess.createStatement(); var rows = statement.executeQuery("SELECT name FROM name_cache")) {
            var names = new TreeSet<String>();
            while (rows.next()) names.add(rows.getString(1));
            return names;
        }
    }
}
