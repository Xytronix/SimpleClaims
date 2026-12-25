package com.buuz135.simpleclaims.claim;

import com.buuz135.simpleclaims.Main;
import com.buuz135.simpleclaims.config.SimpleClaimsConfig;
import com.buuz135.simpleclaims.util.FileUtils;
import com.hypixel.hytale.server.core.Options;
import com.hypixel.hytale.server.core.util.Config;
import dev.unnm3d.codeclib.config.CodecFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimManagerSaveTest {

    @TempDir
    Path directory;
    private ClaimManager manager;

    @BeforeEach
    void open() throws Exception {
        if (Options.getOptionSet() == null) Options.parse(new String[]{"--universe", directory.toString()});
        FileUtils.MAIN_PATH = directory.toString();
        FileUtils.DATABASE_PATH = directory.resolve("SimpleClaims.db").toString();
        Main.CONFIG = Config.preloadedConfig(directory, "SimpleClaims", CodecFactory.createClassCodec(SimpleClaimsConfig.class), new SimpleClaimsConfig());
        var constructor = ClaimManager.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        manager = constructor.newInstance();
    }

    @Test
    void lockedSaveIsRetriedWithoutALaterWrite() throws Exception {
        var attempts = new CountDownLatch(2);
        try (var otherProcess = connect()) {
            otherProcess.setAutoCommit(false);
            savedNames(otherProcess);
            manager.setPlayerName(UUID.randomUUID(), "player", 1);
            manager.runAsync(attempts::countDown);
            assertTrue(attempts.await(60, TimeUnit.SECONDS), "the save was not tried again");
        }
        manager.shutdown();

        try (var otherProcess = connect()) {
            assertEquals(Set.of("player"), savedNames(otherProcess));
        }
    }

    @Test
    void savingAfterShutdownDoesNotThrow() throws Exception {
        manager.setPlayerName(UUID.randomUUID(), "before", 1);
        manager.shutdown();

        assertDoesNotThrow(() -> manager.setPlayerName(UUID.randomUUID(), "after", 1));

        try (var otherProcess = connect()) {
            assertEquals(Set.of("before"), savedNames(otherProcess));
        }
    }

    @Test
    void saveRequestedDuringShutdownIsKept() throws Exception {
        var field = ClaimManager.class.getDeclaredField("executorService");
        field.setAccessible(true);
        var executor = (ExecutorService) field.get(manager);
        manager.runAsync(() -> {
            while (!executor.isShutdown()) Thread.onSpinWait();
            manager.setPlayerName(UUID.randomUUID(), "during", 1);
        });
        manager.shutdown();

        try (var otherProcess = connect()) {
            assertEquals(Set.of("during"), savedNames(otherProcess));
        }
    }

    private static Connection connect() throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + FileUtils.DATABASE_PATH);
    }

    private static Set<String> savedNames(Connection connection) throws Exception {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT name FROM name_cache")) {
            var names = new TreeSet<String>();
            while (rows.next()) names.add(rows.getString(1));
            return names;
        }
    }
}
